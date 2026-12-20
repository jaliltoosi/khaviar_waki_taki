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

/** Membership status of a participant in a group call. */
enum class CallMemberStatus { INVITED, JOINED }

/** One participant of a group call. */
data class CallMember(
    val id: String,
    val name: String,
    val status: CallMemberStatus,
    val isSelf: Boolean = false,
    val isHost: Boolean = false
)

/**
 * Snapshot of the group call this device is in (or is being invited to).
 * [incoming] is true while an invitation is waiting for the user's answer.
 */
data class CallState(
    val callId: String,
    val hostId: String,
    val hostName: String,
    val members: List<CallMember>,
    val speaking: Set<String> = emptySet(),
    val incoming: Boolean = false
) {
    val self: CallMember? get() = members.firstOrNull { it.isSelf }
    val isHost: Boolean get() = self?.isHost == true
    val joinedCount: Int get() = members.count { it.status == CallMemberStatus.JOINED }
    val otherJoinedCount: Int get() = members.count { it.status == CallMemberStatus.JOINED && !it.isSelf }
    val invitedCount: Int get() = members.count { it.status == CallMemberStatus.INVITED && !it.isSelf }
    val canTalk: Boolean get() = self?.status == CallMemberStatus.JOINED && otherJoinedCount > 0
}

/**
 * Local Wi-Fi walkie-talkie.
 *
 * Discovery uses UDP broadcast + multicast on [PORT]. Voice is captured as raw
 * 16 kHz mono PCM and streamed as small UDP datagrams directly to every peer
 * that was discovered, then played back with [AudioTrack].
 *
 * On top of the open channel it supports selective group calls: the host picks
 * exactly which nearby users are invited, invitees accept or decline, and voice
 * for the call is sent only to the members who accepted.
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
    private val onCallChanged: (CallState?) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private class PeerEntry(
        val id: String,
        @Volatile var name: String,
        @Volatile var lastSeen: Long,
        @Volatile var lastVoice: Long,
        @Volatile var address: InetAddress?
    )

    private class CallMemberEntry(
        val id: String,
        @Volatile var name: String,
        @Volatile var status: CallMemberStatus,
        @Volatile var lastVoice: Long = 0L
    )

    private class CallEntry(
        val callId: String,
        val hostId: String,
        @Volatile var hostName: String,
        val isHost: Boolean,
        @Volatile var incoming: Boolean,
        val members: LinkedHashMap<String, CallMemberEntry>,
        @Volatile var revision: Long,
        @Volatile var hostAddress: InetAddress?,
        val startedAt: Long = System.currentTimeMillis()
    ) {
        /** True once the host's sync confirms that this invitee is a joined member. */
        @Volatile var joinedAcknowledged: Boolean = false
    }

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
        private const val CALL_SYNC_INTERVAL_MS = 1500L
        private const val ACCEPT_RETRY_INTERVAL_MS = 900L
        private const val MAX_CALL_MEMBERS = 16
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
    @Volatile private var talkingCallId: String? = null
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var lastRemoteVoiceAt = 0L
    @Volatile private var lastBusy = false
    private var multicastLock: WifiManager.MulticastLock? = null
    private var lastSpeaking: Set<String> = emptySet()

    // All group-call state below is guarded by callLock.
    private val callLock = Any()
    private var activeCall: CallEntry? = null
    private var lastPublishedCall: CallState? = null
    private var lastCallSyncAt = 0L
    @Volatile private var lastAcceptSentAt = 0L
    private val recentlyDeclinedCalls = HashMap<String, Long>()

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
        synchronized(callLock) {
            activeCall = null
            lastPublishedCall = null
        }
        thread(name = "khaviar-receive", isDaemon = true) { receiveLoop(created) }
        thread(name = "khaviar-presence", isDaemon = true) { presenceLoop() }
        thread(name = "khaviar-maintenance", isDaemon = true) { maintenanceLoop() }
        thread(name = "khaviar-player", isDaemon = true) { playbackLoop() }
        main.post {
            onPeers(emptyList())
            onCallChanged(null)
        }
    }

    fun stop() {
        if (!running) return
        running = false
        talking = false
        talkingCallId = null
        try { socket?.close() } catch (_: Exception) { }
        socket = null
        try { multicastLock?.release() } catch (_: Exception) { }
        multicastLock = null
        playbackQueue.clear()
        peers.clear()
        synchronized(callLock) {
            activeCall = null
            lastPublishedCall = null
        }
        main.post {
            onPeers(emptyList())
            onSpeaking(emptySet())
            onAmplitude(0f)
            onTalkingChanged(false)
            onBusyChanged(false)
            onCallChanged(null)
        }
    }

    fun isBusy(): Boolean =
        running && !talking && System.currentTimeMillis() - lastRemoteVoiceAt < BUSY_WINDOW_MS

    fun startTalking(): Boolean {
        if (!running || talking) return false
        if (System.currentTimeMillis() - lastRemoteVoiceAt < 700) return false
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false

        var targetCallId: String? = null
        synchronized(callLock) {
            val call = activeCall
            if (call != null) {
                if (call.incoming) return false
                val self = call.members[selfId]
                if (self == null || self.status != CallMemberStatus.JOINED) return false
                if (call.members.values.none { it.id != selfId && it.status == CallMemberStatus.JOINED }) return false
                targetCallId = call.callId
            }
        }

        talkingCallId = targetCallId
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

    // ------------------------------------------------------------ group calls

    /**
     * Starts a new group call with only the peers in [peerIds]. The host is
     * always part of the call; every selected peer receives an invitation and
     * can accept or decline. Returns true when the call was created.
     */
    fun startGroupCall(peerIds: Collection<String>): Boolean {
        if (!running || talking) return false
        if (socket == null) return false
        var created: CallEntry? = null
        synchronized(callLock) {
            if (activeCall != null) return false
            val selected = peerIds.distinct()
                .filter { it != selfId && peers.containsKey(it) }
                .take(MAX_CALL_MEMBERS - 1)
            val members = LinkedHashMap<String, CallMemberEntry>()
            members[selfId] = CallMemberEntry(selfId, displayName, CallMemberStatus.JOINED)
            for (id in selected) {
                val peer = peers[id] ?: continue
                members[id] = CallMemberEntry(id, peer.name, CallMemberStatus.INVITED)
            }
            if (members.size < 2) return false
            created = CallEntry(
                callId = UUID.randomUUID().toString().replace("-", "").take(12),
                hostId = selfId,
                hostName = displayName,
                isHost = true,
                incoming = false,
                members = members,
                revision = 1L,
                hostAddress = null
            )
            activeCall = created
        }
        val call = created ?: return false
        lastCallSyncAt = System.currentTimeMillis()
        sendCallSync(call)
        publishCallIfChanged()
        return true
    }

    /** Accepts the pending incoming group-call invitation. */
    fun acceptCall(): Boolean {
        val s = socket ?: return false
        var callRef: CallEntry? = null
        var payload: ByteArray? = null
        synchronized(callLock) {
            val call = activeCall ?: return false
            if (call.isHost || !call.incoming) return false
            val self = call.members[selfId] ?: return false
            self.status = CallMemberStatus.JOINED
            call.incoming = false
            call.joinedAcknowledged = false
            callRef = call
            payload = "K1|A|${call.callId}|$selfId|$displayName".toByteArray(Charsets.UTF_8)
        }
        val call = callRef ?: return false
        val bytes = payload ?: return false
        stopTalking()
        lastAcceptSentAt = System.currentTimeMillis()
        peerAddress(call.hostId, call.hostAddress)?.let { sendPacket(s, bytes, it) }
        publishCallIfChanged()
        return true
    }

    /** Declines the pending incoming group-call invitation. */
    fun declineCall(): Boolean {
        val call = synchronized(callLock) { activeCall } ?: return false
        if (call.isHost || !call.incoming) return false
        return leaveCall()
    }

    /**
     * Leaves the current call. If this device is the host, the call ends for
     * every invited/joined member. If an unanswered invite is pending, it is
     * declined instead.
     */
    fun leaveCall(): Boolean {
        val s = socket ?: return false
        var mode = 0 // 0 = none, 1 = decline invite, 2 = host ends call, 3 = member leaves
        var callId = ""
        var hostId = ""
        var hostAddress: InetAddress? = null
        var recipients: List<String> = emptyList()
        synchronized(callLock) {
            val call = activeCall ?: return false
            callId = call.callId
            when {
                call.isHost -> {
                    mode = 2
                    recipients = call.members.values
                        .filter { it.id != selfId }
                        .map { it.id }
                    activeCall = null
                }
                call.incoming -> {
                    mode = 1
                    hostId = call.hostId
                    hostAddress = call.hostAddress
                    activeCall = null
                    val now = System.currentTimeMillis()
                    recentlyDeclinedCalls.entries.removeAll { now - it.value > 10_000L }
                    if (recentlyDeclinedCalls.size > 32) recentlyDeclinedCalls.clear()
                    recentlyDeclinedCalls[callId] = now
                }
                else -> {
                    mode = 3
                    hostId = call.hostId
                    hostAddress = call.hostAddress
                    activeCall = null
                }
            }
        }
        when (mode) {
            1 -> {
                val payload = "K1|D|$callId|$selfId".toByteArray(Charsets.UTF_8)
                peerAddress(hostId, hostAddress)?.let { sendPacket(s, payload, it) }
                main.post { onStatus("دعوت به تماس گروهی رد شد.") }
            }
            2 -> {
                val payload = "K1|E|$callId".toByteArray(Charsets.UTF_8)
                for (id in recipients) {
                    peerAddress(id)?.let { sendPacket(s, payload, it) }
                }
                main.post { onStatus("تماس گروهی پایان یافت.") }
            }
            3 -> {
                val payload = "K1|L|$callId|$selfId".toByteArray(Charsets.UTF_8)
                peerAddress(hostId, hostAddress)?.let { sendPacket(s, payload, it) }
                main.post { onStatus("از تماس گروهی خارج شدی.") }
            }
        }
        stopCallTalking()
        playbackQueue.clear()
        publishCallIfChanged()
        return true
    }

    /**
     * Host only: replaces the selected participants of the active group call.
     * Newly selected nearby users are invited; unselected members are removed
     * (and notified). If nobody remains, the call ends.
     */
    fun updateCallMembers(selectedIds: Collection<String>): Boolean {
        val s = socket ?: return false
        var outcome = 0 // 0 = unchanged, 1 = updated, 2 = call ended
        var callId = ""
        var removedIds: List<String> = emptyList()
        var callRef: CallEntry? = null
        synchronized(callLock) {
            val call = activeCall ?: return false
            if (!call.isHost) return false
            val wanted = selectedIds
                .filter { it != selfId && peers.containsKey(it) }
                .toSet()
            val removed = ArrayList<String>()
            val iterator = call.members.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key == selfId) continue
                if (entry.key !in wanted) {
                    iterator.remove()
                    removed.add(entry.key)
                }
            }
            var changed = removed.isNotEmpty()
            for (id in wanted) {
                if (call.members.containsKey(id)) continue
                if (call.members.size >= MAX_CALL_MEMBERS) break
                val peer = peers[id] ?: continue
                call.members[id] = CallMemberEntry(id, peer.name, CallMemberStatus.INVITED)
                changed = true
            }
            if (!changed) return false
            callId = call.callId
            removedIds = removed
            callRef = call
            if (call.members.size < 2) {
                activeCall = null
                outcome = 2
            } else {
                call.revision += 1
                outcome = 1
            }
        }
        if (outcome == 2) {
            val payload = "K1|E|$callId".toByteArray(Charsets.UTF_8)
            for (id in removedIds) {
                peerAddress(id)?.let { sendPacket(s, payload, it) }
            }
            stopCallTalking()
            playbackQueue.clear()
            main.post { onStatus("تماس گروهی پایان یافت.") }
        } else if (outcome == 1) {
            callRef?.let { sendCallSync(it, removedIds) }
        }
        publishCallIfChanged()
        return outcome != 0
    }

    private fun stopCallTalking() {
        val wasCallTalking = talkingCallId != null
        talkingCallId = null
        if (wasCallTalking && talking) talking = false
    }

    private fun snapshotCallLocked(): CallState? {
        val call = activeCall ?: return null
        val now = System.currentTimeMillis()
        val members = call.members.values.map { entry ->
            CallMember(
                id = entry.id,
                name = entry.name,
                status = entry.status,
                isSelf = entry.id == selfId,
                isHost = entry.id == call.hostId
            )
        }.sortedWith(
            compareBy<CallMember>(
                { if (it.isHost) 0 else 1 },
                { if (it.isSelf) 0 else 1 },
                { it.name.lowercase() }
            )
        )
        val speaking = call.members.values
            .filter {
                it.status == CallMemberStatus.JOINED && it.id != selfId &&
                    now - it.lastVoice < SPEAKING_WINDOW_MS
            }
            .map { it.name }
            .toSet()
        return CallState(
            callId = call.callId,
            hostId = call.hostId,
            hostName = call.hostName,
            members = members,
            speaking = speaking,
            incoming = call.incoming
        )
    }

    private fun publishCallIfChanged() {
        var publish = false
        var snapshot: CallState? = null
        synchronized(callLock) {
            val current = snapshotCallLocked()
            if (current != lastPublishedCall) {
                lastPublishedCall = current
                snapshot = current
                publish = true
            }
        }
        if (publish) {
            val state = snapshot
            main.post { onCallChanged(state) }
        }
    }

    private fun encodeMemberSpec(members: Collection<CallMemberEntry>): String =
        members.joinToString(",") { entry ->
            val code = if (entry.status == CallMemberStatus.JOINED) "J" else "I"
            "${entry.id}:$code"
        }

    private fun parseMemberSpec(spec: String): List<Pair<String, CallMemberStatus>>? {
        if (spec.isBlank()) return null
        val result = ArrayList<Pair<String, CallMemberStatus>>()
        for (part in spec.split(',')) {
            val colon = part.indexOf(':')
            if (colon <= 0 || colon >= part.length - 1) continue
            val id = part.substring(0, colon).trim()
            if (id.isEmpty() || id.length > 40) continue
            val status = if (part.substring(colon + 1).trim().uppercase() == "J") {
                CallMemberStatus.JOINED
            } else {
                CallMemberStatus.INVITED
            }
            if (result.none { it.first == id }) result.add(id to status)
        }
        return result.ifEmpty { null }
    }

    private fun peerAddress(peerId: String, fallback: InetAddress? = null): InetAddress? =
        peers[peerId]?.address ?: fallback

    private fun sendPacket(s: MulticastSocket, payload: ByteArray, address: InetAddress) {
        try {
            s.send(DatagramPacket(payload, payload.size, address, PORT))
        } catch (_: Exception) { }
    }

    /** Host only: unicasts the authoritative call member list to members (and any extra recipients). */
    private fun sendCallSync(call: CallEntry, extraRecipients: Collection<String> = emptyList()) {
        val s = socket ?: return
        val packet = synchronized(callLock) {
            if (activeCall !== call) return
            val bytes = "K1|C|${call.callId}|${call.hostId}|${call.hostName}|${call.revision}|${encodeMemberSpec(call.members.values)}"
                .toByteArray(Charsets.UTF_8)
            val ids = call.members.values
                .filter { it.id != selfId }
                .map { it.id }
                .plus(extraRecipients)
                .filter { it != selfId }
                .distinct()
            bytes to ids
        }
        for (id in packet.second) {
            val address = peerAddress(id) ?: continue
            sendPacket(s, packet.first, address)
        }
    }

    private fun currentCallSyncBytesLocked(call: CallEntry): ByteArray =
        "K1|C|${call.callId}|${call.hostId}|${call.hostName}|${call.revision}|${encodeMemberSpec(call.members.values)}"
            .toByteArray(Charsets.UTF_8)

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
            'C' -> handleCallSync(packet, data, length)
            'A' -> handleCallAccept(packet, data, length)
            'D' -> handleCallDecline(data, length)
            'L' -> handleCallLeave(data, length)
            'E' -> handleCallEnd(data, length)
            'G' -> handleCallVoice(packet, data, length)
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
        // Open-channel voice is muted while a group call is active so calls stay private.
        if (synchronized(callLock) { activeCall != null }) return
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

    private fun handleCallVoice(packet: DatagramPacket, data: ByteArray, length: Int) {
        val callIdEnd = indexOfByte(data, 5, length, '|')
        if (callIdEnd <= 5) return
        val senderEnd = indexOfByte(data, callIdEnd + 1, length, '|')
        if (senderEnd <= callIdEnd + 1) return
        val nameEnd = indexOfByte(data, senderEnd + 1, length, '|')
        if (nameEnd <= senderEnd + 1) return
        val sequenceEnd = indexOfByte(data, nameEnd + 1, length, '|')
        if (sequenceEnd <= nameEnd + 1) return

        val callId = String(data, 5, callIdEnd - 5, Charsets.UTF_8)
        val senderId = String(data, callIdEnd + 1, senderEnd - callIdEnd - 1, Charsets.UTF_8)
        if (senderId == selfId) return
        val senderName = sanitizeName(String(data, senderEnd + 1, nameEnd - senderEnd - 1, Charsets.UTF_8))
        val payloadStart = sequenceEnd + 1
        if (payloadStart >= length) return

        val now = System.currentTimeMillis()
        val accepted = synchronized(callLock) {
            val call = activeCall ?: return@synchronized false
            if (call.callId != callId || call.incoming) return@synchronized false
            val self = call.members[selfId] ?: return@synchronized false
            if (self.status != CallMemberStatus.JOINED) return@synchronized false
            val sender = call.members[senderId] ?: return@synchronized false
            if (sender.status != CallMemberStatus.JOINED) return@synchronized false
            sender.lastVoice = now
            if (senderName.isNotBlank() && sender.name.isBlank()) sender.name = senderName
            true
        }
        if (!accepted) return

        // Keep presence bookkeeping fresh without marking open-channel speech.
        val entry = peers[senderId]
        if (entry == null) {
            peers[senderId] = PeerEntry(senderId, senderName.ifBlank { "کاربر نزدیک" }, now, 0L, packet.address)
        } else {
            entry.lastSeen = now
            entry.address = packet.address
            if (senderName.isNotBlank()) entry.name = senderName
        }
        lastRemoteVoiceAt = now
        if (!talking) {
            val audio = data.copyOfRange(payloadStart, length)
            if (!playbackQueue.offer(audio)) {
                playbackQueue.poll()
                playbackQueue.offer(audio)
            }
        }
    }

    // ------------------------------------------------------ call control packets

    /** K1|C|callId|hostId|hostName|revision|id:J,id:I,... (host -> members) */
    private fun handleCallSync(packet: DatagramPacket, data: ByteArray, length: Int) {
        if (length <= 5) return
        val body = String(data, 5, length - 5, Charsets.UTF_8)
        val parts = body.split('|', limit = 5)
        if (parts.size < 5) return
        val callId = parts[0].trim()
        val hostId = parts[1].trim()
        val hostName = sanitizeName(parts[2]).ifBlank { "میزبان" }
        val revision = parts[3].trim().toLongOrNull() ?: return
        val parsed = parseMemberSpec(parts[4]) ?: return
        if (callId.isEmpty() || callId.length > 40 || hostId.isEmpty() || hostId == selfId) return
        if (parsed.none { it.first == hostId }) return

        var declineSender = false
        var leaveSender = false
        var removedNotice: String? = null
        synchronized(callLock) {
            val existing = activeCall
            if (existing == null) {
                val mine = parsed.firstOrNull { it.first == selfId }?.second
                when (mine) {
                    CallMemberStatus.INVITED -> {
                        // The decline packet may have been lost; decline this invite again for a short while.
                        val declinedAt = recentlyDeclinedCalls[callId]
                        if (declinedAt != null && System.currentTimeMillis() - declinedAt < 10_000L) {
                            declineSender = true
                            return@synchronized
                        }
                        val members = LinkedHashMap<String, CallMemberEntry>()
                        for ((id, status) in parsed) {
                            val name = when {
                                id == hostId -> hostName
                                id == selfId -> displayName
                                else -> peers[id]?.name ?: "کاربر نزدیک"
                            }
                            members[id] = CallMemberEntry(
                                id = id,
                                name = name,
                                status = if (id == selfId) CallMemberStatus.INVITED else status
                            )
                        }
                        activeCall = CallEntry(
                            callId = callId,
                            hostId = hostId,
                            hostName = hostName,
                            isHost = false,
                            incoming = true,
                            members = members,
                            revision = revision,
                            hostAddress = packet.address
                        )
                    }
                    CallMemberStatus.JOINED -> leaveSender = true
                    null -> { }
                }
                return@synchronized
            }

            if (existing.callId != callId || existing.hostId != hostId) {
                val mine = parsed.firstOrNull { it.first == selfId }?.second
                if (mine == CallMemberStatus.INVITED) declineSender = true
                else if (mine == CallMemberStatus.JOINED) leaveSender = true
                return@synchronized
            }
            if (existing.isHost) return@synchronized
            if (revision < existing.revision) return@synchronized

            val parsedSelf = parsed.firstOrNull { it.first == selfId }?.second
            if (parsedSelf == null) {
                // The host removed us from the call (or cancelled the invite).
                removedNotice = if (existing.incoming) {
                    "دعوت به تماس گروهی لغو شد."
                } else {
                    "از تماس گروهی کنار گذاشته شدی."
                }
                activeCall = null
                return@synchronized
            }

            existing.revision = revision
            existing.hostName = hostName
            existing.hostAddress = packet.address

            val wasJoinedLocally = !existing.incoming
            val oldMembers = existing.members
            val newMembers = LinkedHashMap<String, CallMemberEntry>()
            for ((id, status) in parsed) {
                val old = oldMembers[id]
                val name = when {
                    id == hostId -> hostName
                    id == selfId -> displayName
                    old != null && old.name.isNotBlank() -> old.name
                    else -> peers[id]?.name ?: "کاربر نزدیک"
                }
                val effectiveStatus = if (id == selfId && wasJoinedLocally) {
                    CallMemberStatus.JOINED
                } else if (id == selfId) {
                    CallMemberStatus.INVITED
                } else {
                    status
                }
                val entry = CallMemberEntry(id, name, effectiveStatus, old?.lastVoice ?: 0L)
                newMembers[id] = entry
            }
            existing.members.clear()
            existing.members.putAll(newMembers)
            if (wasJoinedLocally) {
                existing.incoming = false
                existing.joinedAcknowledged = parsedSelf == CallMemberStatus.JOINED
            } else {
                existing.incoming = true
                existing.joinedAcknowledged = false
            }
        }

        val s = socket
        if (declineSender && s != null) {
            val payload = "K1|D|$callId|$selfId".toByteArray(Charsets.UTF_8)
            sendPacket(s, payload, packet.address)
        } else if (leaveSender && s != null) {
            val payload = "K1|L|$callId|$selfId".toByteArray(Charsets.UTF_8)
            sendPacket(s, payload, packet.address)
        }
        if (removedNotice != null) {
            stopCallTalking()
            playbackQueue.clear()
            val notice = removedNotice
            main.post { onStatus(notice ?: "") }
        }
        publishCallIfChanged()
    }

    /** K1|A|callId|userId|userName (invitee -> host) */
    private fun handleCallAccept(packet: DatagramPacket, data: ByteArray, length: Int) {
        if (length <= 5) return
        val body = String(data, 5, length - 5, Charsets.UTF_8)
        val parts = body.split('|', limit = 3)
        if (parts.size < 3) return
        val callId = parts[0].trim()
        val userId = parts[1].trim()
        if (userId.isEmpty() || userId == selfId) return
        val s = socket ?: return

        var callRef: CallEntry? = null
        var sendEnd = false
        var sendCurrentSync = false
        synchronized(callLock) {
            val call = activeCall
            if (call == null || !call.isHost || call.callId != callId) {
                sendEnd = true
                return@synchronized
            }
            val member = call.members[userId]
            if (member == null) {
                sendCurrentSync = true
                return@synchronized
            }
            val peer = peers[userId]
            if (peer != null) {
                member.name = peer.name
                if (peer.address == null) peer.address = packet.address
            } else if (member.name.isBlank()) {
                member.name = "کاربر نزدیک"
            }
            if (member.status != CallMemberStatus.JOINED) {
                member.status = CallMemberStatus.JOINED
                member.lastVoice = 0L
                call.revision += 1
            }
            callRef = call
        }

        if (sendEnd) {
            val payload = "K1|E|$callId".toByteArray(Charsets.UTF_8)
            sendPacket(s, payload, packet.address)
            return
        }
        val call = callRef
        if (call != null) {
            sendCallSync(call)
            publishCallIfChanged()
        } else if (sendCurrentSync) {
            val payload = synchronized(callLock) {
                val current = activeCall
                if (current != null && current.isHost && current.callId == callId) {
                    currentCallSyncBytesLocked(current)
                } else {
                    null
                }
            }
            if (payload != null) sendPacket(s, payload, packet.address)
        }
    }

    /** K1|D|callId|userId (invitee -> host): remove the user from the call. */
    private fun handleCallDecline(data: ByteArray, length: Int) {
        if (length <= 5) return
        val parts = String(data, 5, length - 5, Charsets.UTF_8).split('|', limit = 2)
        if (parts.size < 2) return
        val callId = parts[0].trim()
        val userId = parts[1].trim()
        if (userId.isEmpty() || userId == selfId) return
        val s = socket ?: return
        var callRef: CallEntry? = null
        var ended = false
        var removed = false
        synchronized(callLock) {
            val call = activeCall
            if (call == null || !call.isHost || call.callId != callId) return
            if (call.members.remove(userId) == null) return
            removed = true
            if (call.members.size < 2) {
                activeCall = null
                ended = true
            } else {
                call.revision += 1
                callRef = call
            }
        }
        if (!removed) return
        if (ended) {
            stopCallTalking()
            playbackQueue.clear()
            main.post { onStatus("تماس گروهی پایان یافت.") }
        } else {
            callRef?.let { sendCallSync(it) }
        }
        publishCallIfChanged()
    }

    /** K1|L|callId|userId (member -> host): the member left the call. */
    private fun handleCallLeave(data: ByteArray, length: Int) {
        if (length <= 5) return
        val parts = String(data, 5, length - 5, Charsets.UTF_8).split('|', limit = 2)
        if (parts.size < 2) return
        val callId = parts[0].trim()
        val userId = parts[1].trim()
        if (userId.isEmpty() || userId == selfId) return
        val s = socket ?: return
        var callRef: CallEntry? = null
        var ended = false
        var removed = false
        synchronized(callLock) {
            val call = activeCall
            if (call == null || !call.isHost || call.callId != callId) return
            if (call.members.remove(userId) == null) return
            removed = true
            if (call.members.size < 2) {
                activeCall = null
                ended = true
            } else {
                call.revision += 1
                callRef = call
            }
        }
        if (!removed) return
        if (ended) {
            stopCallTalking()
            playbackQueue.clear()
            main.post { onStatus("تماس گروهی پایان یافت.") }
        } else {
            // Also send the final list to the leaver so a lost LEAVE packet cannot keep them in the call.
            callRef?.let { sendCallSync(it, listOf(userId)) }
        }
        publishCallIfChanged()
    }

    /** K1|E|callId (host -> everyone): the call is over. */
    private fun handleCallEnd(data: ByteArray, length: Int) {
        if (length <= 5) return
        val callId = String(data, 5, length - 5, Charsets.UTF_8).trim()
        if (callId.isEmpty()) return
        var handled = false
        var wasIncoming = false
        synchronized(callLock) {
            val call = activeCall ?: return
            if (call.callId != callId) return
            wasIncoming = call.incoming && !call.isHost
            activeCall = null
            handled = true
        }
        if (!handled) return
        stopCallTalking()
        playbackQueue.clear()
        publishCallIfChanged()
        main.post {
            onStatus(if (wasIncoming) "دعوت به تماس گروهی لغو شد." else "تماس گروهی پایان یافت.")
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

            maintainCall(now)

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

            publishCallIfChanged()

            try { Thread.sleep(300) } catch (_: InterruptedException) { break }
        }
    }

    private fun maintainCall(now: Long) {
        val s = socket ?: return
        var syncCall: CallEntry? = null
        var extraRemoved: List<String> = emptyList()
        var endedNotice: String? = null
        var resendAcceptTo: InetAddress? = null
        var acceptPayload: ByteArray? = null

        synchronized(callLock) {
            val call = activeCall ?: return
            if (call.isHost) {
                // Remove members that disappeared from the LAN.
                if (now - call.startedAt > PEER_TIMEOUT_MS) {
                    val stale = call.members.values
                        .filter { it.id != selfId && peers[it.id] == null }
                        .map { it.id }
                    if (stale.isNotEmpty()) {
                        for (id in stale) call.members.remove(id)
                        if (call.members.size < 2) {
                            activeCall = null
                            endedNotice = "تماس گروهی پایان یافت."
                        } else {
                            call.revision += 1
                            syncCall = call
                            extraRemoved = stale
                        }
                    }
                }
                if (activeCall === call && now - lastCallSyncAt >= CALL_SYNC_INTERVAL_MS) {
                    lastCallSyncAt = now
                    syncCall = call
                }
            } else {
                // Invitee: the call depends on the host being reachable.
                if (peers[call.hostId] == null && now - call.startedAt > PEER_TIMEOUT_MS) {
                    activeCall = null
                    endedNotice = if (call.incoming) "دعوت به تماس گروهی منقضی شد." else "ارتباط با میزبان تماس قطع شد."
                } else if (!call.incoming && !call.joinedAcknowledged && now - lastAcceptSentAt >= ACCEPT_RETRY_INTERVAL_MS) {
                    // Keep retrying ACCEPT until the host confirms us as a joined member.
                    val address = peerAddress(call.hostId, call.hostAddress)
                    if (address != null) {
                        lastAcceptSentAt = now
                        acceptPayload = "K1|A|${call.callId}|$selfId|$displayName".toByteArray(Charsets.UTF_8)
                        resendAcceptTo = address
                    }
                }
            }
        }

        if (endedNotice != null) {
            stopCallTalking()
            playbackQueue.clear()
            val notice = endedNotice
            main.post { onStatus(notice ?: "") }
        }
        val payload = acceptPayload
        val to = resendAcceptTo
        if (payload != null && to != null) sendPacket(s, payload, to)
        syncCall?.let { sendCallSync(it, extraRemoved) }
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
            talkingCallId = null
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
        val callId = talkingCallId
        if (callId != null) {
            // Call voice goes only to accepted members of that call.
            val targets = synchronized(callLock) {
                val call = activeCall
                if (call == null || call.callId != callId || call.incoming) return
                val self = call.members[selfId]
                if (self == null || self.status != CallMemberStatus.JOINED) return
                call.members.values
                    .filter { it.id != selfId && it.status == CallMemberStatus.JOINED }
                    .mapNotNull { member -> peers[member.id]?.address }
            }
            if (targets.isEmpty()) return
            val header = "K1|G|$callId|$selfId|$displayName|$sequence|".toByteArray(Charsets.UTF_8)
            val payload = ByteArray(header.size + length)
            System.arraycopy(header, 0, payload, 0, header.size)
            System.arraycopy(buffer, 0, payload, header.size, length)
            for (address in targets) sendPacket(s, payload, address)
            return
        }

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
