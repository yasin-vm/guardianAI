package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.guardianai.app.data.DnsDecision
import com.guardianai.app.data.DnsFilterPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-only DNS filter VpnService.
 * Routes only DNS traffic (10.8.0.1 -> 10.8.0.2/32) so normal app data flows directly.
 * Blocked domains get an immediate 0.0.0.0 A-record reply and increment a local-only counter.
 * ZERO browsing history or domain names are stored or uploaded.
 */
class LocalDnsFilterVpnService : VpnService() {
    private var tunInterface: ParcelFileDescriptor? = null
    private var workerThread: Thread? = null
    private val running = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopFilter()
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundNotification()
        startFilter()
        return START_STICKY
    }

    override fun onDestroy() {
        stopFilter()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Safe Web Filter",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "On-device DNS filter status."
            }
            manager?.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Safe Web & YouTube Filter active")
            .setContentText("Filtering adult & gambling domains on-device.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching { startForeground(NOTIFICATION_ID, notification) }
    }

    private fun startFilter() {
        if (running.getAndSet(true)) return
        runCatching {
            val builder = Builder()
                .setSession("GuardianAI Safe Web Filter")
                .addAddress("10.8.0.2", 32)
                .addDnsServer("10.8.0.1")
                .addRoute("10.8.0.1", 32)
                .setMtu(1500)
            BYPASSED_PACKAGES.forEach { pkg ->
                runCatching { builder.addDisallowedApplication(pkg) }
            }
            tunInterface = builder.establish()
        }.onFailure {
            Log.w(TAG, "Unable to establish DNS filter VPN: ${it.javaClass.simpleName}")
            running.set(false)
            _isRunning.value = false
            return
        }
        val pfd = tunInterface ?: run {
            running.set(false)
            _isRunning.value = false
            return
        }
        _isRunning.value = true
        workerThread = Thread({ runPacketLoop(pfd) }, "guardian-dns-filter").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopFilter() {
        running.set(false)
        _isRunning.value = false
        workerThread?.interrupt()
        workerThread = null
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    private fun runPacketLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(1500)
        val upstream = runCatching { InetAddress.getByName(UPSTREAM_DNS) }.getOrNull() ?: return

        while (running.get() && !Thread.currentThread().isInterrupted) {
            val length = try {
                input.read(buffer)
            } catch (_: Exception) {
                break
            }
            if (length <= 28) continue

            // IPv4 only
            val version = (buffer[0].toInt() ushr 4) and 0x0F
            if (version != 4) continue
            val ihl = (buffer[0].toInt() and 0x0F) * 4
            if (ihl < 20 || length < ihl + 8) continue
            val protocol = buffer[9].toInt() and 0xFF
            if (protocol != 17) continue // UDP only

            val dstPort = readU16(buffer, ihl + 2)
            if (dstPort != 53) continue

            val udpLength = readU16(buffer, ihl + 4)
            val dnsOffset = ihl + 8
            val dnsLength = (udpLength - 8).coerceAtMost(length - dnsOffset)
            if (dnsLength < 12) continue

            val queryPayload = buffer.copyOfRange(dnsOffset, dnsOffset + dnsLength)
            val domain = parseQueryDomain(queryPayload)
            val decision = if (domain != null) DnsFilterPolicy.classifyDomain(domain) else DnsDecision.ALLOW

            val dnsResponse = if (decision == DnsDecision.BLOCK) {
                DnsFilterPolicy.incrementBlockedCountToday(applicationContext)
                buildBlockedAResponse(queryPayload)
            } else {
                forwardDnsQuery(queryPayload, upstream)
            } ?: continue

            val replyPacket = buildIpv4UdpReply(buffer, ihl, dnsResponse)
            runCatching { output.write(replyPacket) }
        }
    }

    private fun forwardDnsQuery(query: ByteArray, upstream: InetAddress): ByteArray? {
        return runCatching {
            DatagramSocket().use { socket ->
                protect(socket)
                socket.soTimeout = 1_500
                socket.send(DatagramPacket(query, query.size, upstream, 53))
                val replyBuf = ByteArray(1400)
                val reply = DatagramPacket(replyBuf, replyBuf.size)
                socket.receive(reply)
                replyBuf.copyOfRange(0, reply.length)
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "GuardianDnsVpn"
        private const val CHANNEL_ID = "guardian_dns_filter"
        private const val NOTIFICATION_ID = 9450
        private const val UPSTREAM_DNS = "1.1.1.1"
        private val BYPASSED_PACKAGES = listOf(
            "com.guardianai.app",
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.whatsapp",
        )
        const val ACTION_START = "com.guardianai.app.DNS_FILTER_START"
        const val ACTION_STOP = "com.guardianai.app.DNS_FILTER_STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        internal fun parseQueryDomain(dns: ByteArray): String? {
            if (dns.size < 13) return null
            var pos = 12
            val labels = mutableListOf<String>()
            var steps = 0
            while (pos < dns.size && steps < 64) {
                steps += 1
                val len = dns[pos].toInt() and 0xFF
                if (len == 0) break
                if ((len and 0xC0) != 0) return null
                pos += 1
                if (pos + len > dns.size) return null
                labels.add(String(dns, pos, len, Charsets.US_ASCII))
                pos += len
            }
            return if (labels.isEmpty()) null else labels.joinToString(".")
        }

        internal fun buildBlockedAResponse(query: ByteArray): ByteArray? {
            if (query.size < 12) return null
            // Find end of QNAME + QTYPE (2) + QCLASS (2)
            var pos = 12
            while (pos < query.size) {
                val len = query[pos].toInt() and 0xFF
                if (len == 0) {
                    pos += 1
                    break
                }
                if ((len and 0xC0) != 0) return null
                pos += 1 + len
            }
            val questionEnd = pos + 4
            if (questionEnd > query.size) return null

            val response = ByteArray(questionEnd + 16)
            System.arraycopy(query, 0, response, 0, questionEnd)
            // Standard query response, no error, recursion available
            response[2] = 0x81.toByte()
            response[3] = 0x80.toByte()
            // ANCOUNT = 1
            response[6] = 0x00
            response[7] = 0x01
            // NSCOUNT = 0, ARCOUNT = 0
            response[8] = 0x00
            response[9] = 0x00
            response[10] = 0x00
            response[11] = 0x00
            // Answer pointer to offset 12 (0xC00C)
            var a = questionEnd
            response[a++] = 0xC0.toByte()
            response[a++] = 0x0C.toByte()
            // TYPE A (1), CLASS IN (1)
            response[a++] = 0x00
            response[a++] = 0x01
            response[a++] = 0x00
            response[a++] = 0x01
            // TTL = 60s
            response[a++] = 0x00
            response[a++] = 0x00
            response[a++] = 0x00
            response[a++] = 0x3C
            // RDLENGTH = 4, RDATA = 0.0.0.0
            response[a++] = 0x00
            response[a++] = 0x04
            response[a++] = 0x00
            response[a++] = 0x00
            response[a++] = 0x00
            response[a] = 0x00
            return response
        }

        private fun buildIpv4UdpReply(request: ByteArray, reqIhl: Int, dnsReply: ByteArray): ByteArray {
            val ipHeaderLen = 20
            val udpLen = 8 + dnsReply.size
            val totalLen = ipHeaderLen + udpLen
            val packet = ByteArray(totalLen)

            // IPv4 header
            packet[0] = 0x45
            packet[1] = 0x00
            writeU16(packet, 2, totalLen)
            writeU16(packet, 4, 0)
            writeU16(packet, 6, 0x4000) // Don't fragment
            packet[8] = 64 // TTL
            packet[9] = 17 // UDP
            // Swap src/dst IP addresses
            System.arraycopy(request, 16, packet, 12, 4)
            System.arraycopy(request, 12, packet, 16, 4)
            writeU16(packet, 10, computeIpChecksum(packet, 0, ipHeaderLen))

            // UDP header (swap src/dst ports)
            val srcPort = readU16(request, reqIhl)
            val dstPort = readU16(request, reqIhl + 2)
            writeU16(packet, ipHeaderLen, dstPort)
            writeU16(packet, ipHeaderLen + 2, srcPort)
            writeU16(packet, ipHeaderLen + 4, udpLen)
            System.arraycopy(dnsReply, 0, packet, ipHeaderLen + 8, dnsReply.size)
            writeU16(packet, ipHeaderLen + 6, computeUdpChecksum(packet, ipHeaderLen, udpLen))
            return packet
        }

        private fun readU16(buf: ByteArray, offset: Int): Int =
            ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

        private fun writeU16(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = ((value ushr 8) and 0xFF).toByte()
            buf[offset + 1] = (value and 0xFF).toByte()
        }

        private fun computeIpChecksum(buf: ByteArray, offset: Int, length: Int): Int {
            var sum = 0
            var i = offset
            while (i < offset + length) {
                val word = ((buf[i].toInt() and 0xFF) shl 8) or
                    (if (i + 1 < offset + length) buf[i + 1].toInt() and 0xFF else 0)
                sum += word
                while ((sum ushr 16) != 0) {
                    sum = (sum and 0xFFFF) + (sum ushr 16)
                }
                i += 2
            }
            return sum.inv() and 0xFFFF
        }

        private fun computeUdpChecksum(packet: ByteArray, udpOffset: Int, udpLen: Int): Int {
            var sum = 0
            // Pseudo-header: src IP, dst IP, zero+protocol(17), UDP length
            for (i in 12 until 20 step 2) {
                sum += readU16(packet, i)
            }
            sum += 17
            sum += udpLen
            var i = udpOffset
            val end = udpOffset + udpLen
            while (i < end) {
                val high = (packet[i].toInt() and 0xFF) shl 8
                val low = if (i + 1 < end) packet[i + 1].toInt() and 0xFF else 0
                sum += high or low
                i += 2
            }
            while ((sum ushr 16) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            val result = sum.inv() and 0xFFFF
            return if (result == 0) 0xFFFF else result
        }
    }
}
