package com.khaviar.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.max

/** A user that has announced itself on the local Wi-Fi network. */
data class NearPeer(val id: String, val name: String)

/** A text message exchanged with nearby users. */
data class NearMessage(
    val id: String,
    val from: String,
    val text: String,
    val timestamp: Long,
    val mine: Boolean
)

/**
 * Local Wi-Fi walkie-talkie.
 *
 * Discovery uses UDP broadcast + multicast on [PORT]. Voice is captured as raw
 * 16 kHz mono PCM and streamed as small UDP datagrams directly to every peer
 * that was discovered, then played back with [AudioTrack].
 */
class LanWalkie(
    context: Context,
    username: String,
    private val onPeers: (List<NearPeer>) -> Unit,
    private val onSpeaking: (Set<String>) -> Unit,
    private val onTextMessage: (NearMessage) -> Unit,
    private val onAmplitude: (Float) -> Unit,
    private val onTalkingChanged: (Boolean) -> Unit,
    private val onBusyChanged: (Boolean) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private class PeerEntry(
        val id: String,
        @Volatile var name: String,
        @Volatile var lastSeen: Long,
        @Volatile var lastVoice: Long,
        @Volatile var address: InetAddress?
    )

    companion object {
        const val PORT = 45871
        const val SAMPLE_RATE = 16000
        const val CHUNK_SIZE = 640 // 20 ms of 16-bit mono audio

        private val GROUP_ADDRESS: InetAddress = InetAddress.getByName("239.255.77.77")
        private const val PRESENCE_INTERVAL_MS = 2000L
        private const val PEER_TIMEOUT_MS = 6500L
        private const val SPEAKING_WINDOW_MS = 1400L
        private const val BUSY_WINDOW_MS = 900L
        private const val MAX_TEXT_LENGTH = 500
    }

    private val appContext = context.applicationContext
    private val selfId = UUID.randomUUID().toString().replace("-", "").take(10)
    private val displayName = sanitizeName(username)
    private val main = Handler(Looper.getMainLooper())
    private val peers = ConcurrentHashMap<String, PeerEntry>()
    private val playbackQueue = LinkedBlockingQueue<ByteArray>(60)
    private val seenMessages = LinkedHashSet<String>()
    private val messageCounter = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile private var running = false
    @Volatile private var talking = false
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var lastRemoteVoiceAt = 0L
    @Volatile private var lastBusy = false
    private var multicastLock: WifiManager.MulticastLock? = null
    private var lastSpeaking: Set<String> = emptySet()

    fun start() {
        if (running) return
        running = true
        acquireMulticastLock()
        val created = createSocket()
        if (created == null) {
            main.post { onStatus("اتصال به شبکهٔ محلی برقرار نشد. وای‌فای را بررسی کن.") }
            return
        }
        socket = created
        thread(name = "khaviar-receive", isDaemon = true) { receiveLoop(created) }
        thread(name = "khaviar-presence", isDaemon = true) { presenceLoop() }
        thread(name = "khaviar-maintenance", isDaemon = true) { maintenanceLoop() }
        thread(name = "khaviar-player", isDaemon = true) { playbackLoop() }
        main.post { onPeers(emptyList()) }
    }

    fun stop() {
        if (!running) return
        running = false
        talking = false
        try { socket?.close() } catch (_: Exception) { }
        socket = null
        try { multicastLock?.release() } catch (_: Exception) { }
        multicastLock = null
        playbackQueue.clear()
        peers.clear()
        main.post {
            onPeers(emptyList())
            onSpeaking(emptySet())
            onAmplitude(0f)
            onTalkingChanged(false)
            onBusyChanged(false)
        }
    }

    fun isBusy(): Boolean =
        running && !talking && System.currentTimeMillis() - lastRemoteVoiceAt < BUSY_WINDOW_MS

    fun startTalking(): Boolean {
        if (!running || talking) return false
        if (System.currentTimeMillis() - lastRemoteVoiceAt < 700) return false
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        talking = true
        playbackQueue.clear()
        lastBusy = false
        main.post {
            onTalkingChanged(true)
            onBusyChanged(false)
        }
        thread(name = "khaviar-mic", isDaemon = true) { recordLoop() }
        return true
    }

    fun stopTalking() {
        talking = false
    }

    /** Sends a text message to every nearby user. Returns the locally rendered message. */
    fun sendText(raw: String): NearMessage? {
        if (!running) return null
        val text = raw.trim().take(MAX_TEXT_LENGTH)
        if (text.isEmpty()) return null
        val s = socket ?: return null

        val timestamp = System.currentTimeMillis()
        val messageId = "$selfId-${timestamp.toString(36)}-${messageCounter.incrementAndGet()}"
        val payload = "K1|T|$selfId|$displayName|$messageId|$timestamp|$text"
            .toByteArray(Charsets.UTF_8)

        for (peer in peers.values) {
            val address = peer.address ?: continue
            try {
                s.send(DatagramPacket(payload, payload.size, address, PORT))
            } catch (_: Exception) { }
        }
        try {
            s.send(DatagramPacket(payload, payload.size, GROUP_ADDRESS, PORT))
        } catch (_: Exception) { }
        try {
            s.send(DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), PORT))
        } catch (_: Exception) { }

        return NearMessage(messageId, displayName, text, timestamp, mine = true)
    }

    // ---------------------------------------------------------------- sockets

    private fun createSocket(): MulticastSocket? = try {
        val s = MulticastSocket(null as SocketAddress?)
        s.reuseAddress = true
        s.broadcast = true
        s.timeToLive = 2
        s.bind(InetSocketAddress(PORT))
        findWifiInterface()?.let { iface ->
            try { s.networkInterface = iface } catch (_: Exception) { }
        }
        try { s.joinGroup(GROUP_ADDRESS) } catch (_: Exception) { }
        s
    } catch (_: Exception) {
        null
    }

    private fun findWifiInterface(): NetworkInterface? = try {
        val all = java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
        all.firstOrNull { iface ->
            iface.isUp && !iface.isLoopback &&
                (iface.name.startsWith("wlan") || iface.name.startsWith("ap"))
        }
    } catch (_: Exception) {
        null
    }

    private fun receiveLoop(s: MulticastSocket) {
        val buffer = ByteArray(2048)
        val packet = DatagramPacket(buffer, buffer.size)
        while (running) {
            try {
                packet.setLength(buffer.size)
                s.receive(packet)
                handlePacket(packet)
            } catch (_: Exception) {
                if (!running) break
                try { Thread.sleep(80) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun presenceLoop() {
        val payload = "K1|P|$selfId|$displayName".toByteArray(Charsets.UTF_8)
        val broadcast = try { InetAddress.getByName("255.255.255.255") } catch (_: Exception) { null }
        while (running) {
            val s = socket
            if (s == null) break
            try {
                if (broadcast != null) s.send(DatagramPacket(payload, payload.size, broadcast, PORT))
            } catch (_: Exception) { }
            try {
                s.send(DatagramPacket(payload, payload.size, GROUP_ADDRESS, PORT))
            } catch (_: Exception) { }
            try { Thread.sleep(PRESENCE_INTERVAL_MS) } catch (_: InterruptedException) { break }
        }
    }

    private fun handlePacket(packet: DatagramPacket) {
        val data = packet.data
        val length = packet.length
        if (length < 7) return
        if (data[0] != 'K'.code.toByte() || data[1] != '1'.code.toByte() || data[2] != '|'.code.toByte()) return
        when (data[3].toInt().toChar()) {
            'P' -> handlePresence(packet, data, length)
            'V' -> handleVoice(packet, data, length)
            'T' -> handleText(packet, data, length)
            'B' -> handleBye(data, length)
        }
    }

    private fun handlePresence(packet: DatagramPacket, data: ByteArray, length: Int) {
        if (length < 9 || data[4] != '|'.code.toByte()) return
        val body = String(data, 5, length - 5, Charsets.UTF_8)
        val separator = body.indexOf('|')
        if (separator <= 0) return
        val id = body.substring(0, separator)
        val name = sanitizeName(body.substring(separator + 1))
        if (id == selfId || name.isBlank()) return

        val now = System.currentTimeMillis()
        val existing = peers[id]
        if (existing == null) {
            peers[id] = PeerEntry(id, name, now, 0L, packet.address)
        } else {
            existing.name = name
            existing.lastSeen = now
            existing.address = packet.address
        }
        main.post { publishPeers() }
    }

    private fun handleVoice(packet: DatagramPacket, data: ByteArray, length: Int) {
        val idEnd = indexOfByte(data, 5, length, '|')
        if (idEnd <= 5) return
        val nameEnd = indexOfByte(data, idEnd + 1, length, '|')
        if (nameEnd <= idEnd + 1) return
        val sequenceEnd = indexOfByte(data, nameEnd + 1, length, '|')
        if (sequenceEnd <= nameEnd + 1) return

        val id = String(data, 5, idEnd - 5, Charsets.UTF_8)
        if (id == selfId) return

        val name = sanitizeName(String(data, idEnd + 1, nameEnd - idEnd - 1, Charsets.UTF_8))
        val payloadStart = sequenceEnd + 1
        if (payloadStart >= length) return

        val now = System.currentTimeMillis()
        lastRemoteVoiceAt = now

        val entry = peers[id]
        if (entry == null) {
            peers[id] = PeerEntry(id, name.ifBlank { "کاربر نزدیک" }, now, now, packet.address)
        } else {
            entry.lastSeen = now
            entry.lastVoice = now
            entry.address = packet.address
            if (name.isNotBlank()) entry.name = name
        }

        if (!talking) {
            val audio = data.copyOfRange(payloadStart, length)
            if (!playbackQueue.offer(audio)) {
                playbackQueue.poll()
                playbackQueue.offer(audio)
            }
        }
    }

    private fun handleText(packet: DatagramPacket, data: ByteArray, length: Int) {
        val idEnd = indexOfByte(data, 5, length, '|')
        if (idEnd <= 5) return
        val nameEnd = indexOfByte(data, idEnd + 1, length, '|')
        if (nameEnd <= idEnd + 1) return
        val messageIdEnd = indexOfByte(data, nameEnd + 1, length, '|')
        if (messageIdEnd <= nameEnd + 1) return
        val timeEnd = indexOfByte(data, messageIdEnd + 1, length, '|')
        if (timeEnd <= messageIdEnd + 1) return

        val senderId = String(data, 5, idEnd - 5, Charsets.UTF_8)
        if (senderId == selfId) return

        val senderName = sanitizeName(
            String(data, idEnd + 1, nameEnd - idEnd - 1, Charsets.UTF_8)
        ).ifBlank { "کاربر نزدیک" }
        val messageId = String(data, nameEnd + 1, messageIdEnd - nameEnd - 1, Charsets.UTF_8)
        val timestamp = String(
            data, messageIdEnd + 1, timeEnd - messageIdEnd - 1, Charsets.UTF_8
        ).toLongOrNull() ?: System.currentTimeMillis()
        val text = String(data, timeEnd + 1, length - timeEnd - 1, Charsets.UTF_8)
            .take(MAX_TEXT_LENGTH)
        if (messageId.isBlank() || text.isBlank()) return
        if (!rememberIncomingMessage(messageId)) return

        val now = System.currentTimeMillis()
        val existing = peers[senderId]
        if (existing == null) {
            peers[senderId] = PeerEntry(senderId, senderName, now, 0L, packet.address)
        } else {
            existing.name = senderName
            existing.lastSeen = now
            existing.address = packet.address
        }

        val message = NearMessage(messageId, senderName, text, timestamp, mine = false)
        main.post {
            onTextMessage(message)
            publishPeers()
        }
    }

    /** Returns true the first time a message id is seen, false for duplicates. */
    private fun rememberIncomingMessage(messageId: String): Boolean = synchronized(seenMessages) {
        if (seenMessages.contains(messageId)) {
            false
        } else {
            seenMessages.add(messageId)
            if (seenMessages.size > 400) {
                val iterator = seenMessages.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            true
        }
    }

    private fun handleBye(data: ByteArray, length: Int) {
        if (length <= 5 || data[4] != '|'.code.toByte()) return
        val id = String(data, 5, length - 5, Charsets.UTF_8)
        if (peers.remove(id) != null) main.post { publishPeers() }
    }

    private fun maintenanceLoop() {
        while (running) {
            val now = System.currentTimeMillis()

            var removed = false
            for ((key, peer) in peers) {
                if (now - peer.lastSeen > PEER_TIMEOUT_MS) {
                    peers.remove(key)
                    removed = true
                }
            }
            if (removed) main.post { publishPeers() }

            val speaking = peers.values
                .filter { now - it.lastVoice < SPEAKING_WINDOW_MS }
                .map { it.name }
                .toSet()
            if (speaking != lastSpeaking) {
                lastSpeaking = speaking
                main.post { onSpeaking(speaking) }
            }

            val busy = !talking && now - lastRemoteVoiceAt < BUSY_WINDOW_MS
            if (busy != lastBusy) {
                lastBusy = busy
                main.post { onBusyChanged(busy) }
            }

            try { Thread.sleep(300) } catch (_: InterruptedException) { break }
        }
    }

    private fun publishPeers() {
        onPeers(
            peers.values
                .map { NearPeer(it.id, it.name) }
                .sortedBy { it.name.lowercase() }
        )
    }

    private fun indexOfByte(data: ByteArray, start: Int, end: Int, value: Char): Int {
        val byte = value.code.toByte()
        for (i in start until end) if (data[i] == byte) return i
        return -1
    }

    private fun acquireMulticastLock() {
        try {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            multicastLock = wifi.createMulticastLock("khaviar-walkie").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ audio

    private fun recordLoop() {
        var recorder: AudioRecord? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuffer * 2, 8192)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                main.post { onStatus("میکروفون در دسترس نیست.") }
                return
            }
            recorder.startRecording()

            val buffer = ByteArray(CHUNK_SIZE)
            var sequence = 0
            var lastAmplitudeAt = 0L

            while (talking && running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue

                val now = System.currentTimeMillis()
                if (now - lastAmplitudeAt > 55) {
                    lastAmplitudeAt = now
                    main.post { onAmplitude(levelOf(buffer, read)) }
                }
                sendVoice(buffer, read, sequence++)
            }
        } catch (_: Exception) {
            main.post { onStatus("ارسال صدا انجام نشد.") }
        } finally {
            talking = false
            try { recorder?.stop() } catch (_: Exception) { }
            try { recorder?.release() } catch (_: Exception) { }
            main.post {
                onAmplitude(0f)
                onTalkingChanged(false)
            }
        }
    }

    private fun levelOf(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        var index = 0
        while (index + 1 < length) {
            val raw = ((buffer[index + 1].toInt() and 0xFF) shl 8) or (buffer[index].toInt() and 0xFF)
            val sample = if (raw > 32767) raw - 65536 else raw
            sum += sample.toDouble() * sample
            index += 2
        }
        val count = max(length / 2, 1)
        val rms = kotlin.math.sqrt(sum / count)
        return (rms / 6000.0).coerceIn(0.0, 1.0).toFloat()
    }

    private fun sendVoice(buffer: ByteArray, length: Int, sequence: Int) {
        val s = socket ?: return
        val header = "K1|V|$selfId|$displayName|$sequence|".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(header.size + length)
        System.arraycopy(header, 0, payload, 0, header.size)
        System.arraycopy(buffer, 0, payload, header.size, length)

        for (peer in peers.values) {
            val address = peer.address ?: continue
            try {
                s.send(DatagramPacket(payload, payload.size, address, PORT))
            } catch (_: Exception) { }
        }
    }

    private fun playbackLoop() {
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuffer * 3, 4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            return
        }

        val silence = ByteArray(CHUNK_SIZE)
        var playing = false
        try {
            while (running) {
                val chunk = playbackQueue.poll(20, TimeUnit.MILLISECONDS)
                if (chunk != null) {
                    if (!playing) {
                        track.play()
                        playing = true
                    }
                    track.write(chunk, 0, chunk.size)
                } else if (playing) {
                    if (System.currentTimeMillis() - lastRemoteVoiceAt > 500) {
                        try { track.pause(); track.flush() } catch (_: Exception) { }
                        playing = false
                    } else {
                        track.write(silence, 0, silence.size)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { track.release() } catch (_: Exception) { }
        }
    }
}

/** True when the active network is Wi-Fi. */
fun isOnWifi(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

private fun sanitizeName(raw: String): String =
    raw.replace("|", " ")
        .replace("\n", " ")
        .replace("\r", " ")
        .trim()
        .take(20)
