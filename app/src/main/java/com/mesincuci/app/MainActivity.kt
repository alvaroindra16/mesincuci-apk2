package com.mesincuci.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var layoutStatus: LinearLayout
    private lateinit var txtStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnRetry: Button

    private val udpPort = 4210
    private val discoverMsg = "DISCOVER_MESINCUCI"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        layoutStatus = findViewById(R.id.layoutStatus)
        txtStatus = findViewById(R.id.txtStatus)
        progressBar = findViewById(R.id.progressBar)
        btnRetry = findViewById(R.id.btnRetry)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = WebViewClient()

        btnRetry.setOnClickListener { cariEspUdp() }

        cariEspUdp()
    }

    private fun getSubnetBroadcast(wifiManager: WifiManager): InetAddress {
        val dhcp = wifiManager.dhcpInfo
        val broadcast = (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
        val quads = ByteArray(4)
        for (k in 0..3) {
            quads[k] = ((broadcast shr k * 8) and 0xFF).toByte()
        }
        return InetAddress.getByAddress(quads)
    }

    private fun cariEspUdp() {
        layoutStatus.visibility = View.VISIBLE
        webView.visibility = View.GONE
        progressBar.visibility = View.VISIBLE
        btnRetry.visibility = View.GONE
        txtStatus.text = "Mencari Mesin Cuci di WiFi..."

        thread {
            var socket: DatagramSocket? = null
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifiManager.createMulticastLock("mesincuci_udp_lock")
            lock.setReferenceCounted(true)

            try {
                lock.acquire()

                socket = DatagramSocket(null)
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(udpPort))
                socket.broadcast = true

                val sendData = discoverMsg.toByteArray()

                // 1. Kirim ke global broadcast (255.255.255.255)
                val globalBroadcast = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(sendData, sendData.size, globalBroadcast, udpPort))

                // 2. Kirim juga ke broadcast subnet WiFi (misal 192.168.137.255)
                try {
                    val subnetBroadcast = getSubnetBroadcast(wifiManager)
                    socket.send(DatagramPacket(sendData, sendData.size, subnetBroadcast, udpPort))
                } catch (_: Exception) { }

                // 3. Kumpulkan semua balasan selama 3 detik (abaikan pantulan broadcast sendiri)
                val recvBuf = ByteArray(256)
                val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                val daftarMesin = linkedMapOf<String, String>()
                val startTime = System.currentTimeMillis()
                val durasiScanMs = 3000L

                try {
                    while (System.currentTimeMillis() - startTime < durasiScanMs) {
                        val sisaWaktu = (durasiScanMs - (System.currentTimeMillis() - startTime)).toInt()
                        if (sisaWaktu <= 0) break

                        socket.soTimeout = sisaWaktu
                        socket.receive(recvPacket)

                        val response = String(recvPacket.data, 0, recvPacket.length).trim()

                        // Abaikan pantulan pesan broadcast dari HP sendiri
                        if (response == discoverMsg) continue

                        if (response.startsWith("MESINCUCI_IP:")) {
                            val payload = response.removePrefix("MESINCUCI_IP:").trim()
                            val parts = payload.split("|")
                            val espIp = parts[0].trim()
                            val espNama = if (parts.size > 1) parts[1].trim() else "Mesin Cuci ($espIp)"

                            daftarMesin[espIp] = espNama
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // Normal: waktu tunggu 3 detik selesai
                }

                // 4. Tampilkan hasil sesuai jumlah mesin cuci yang ditemukan
                runOnUiThread {
                    when (daftarMesin.size) {
                        0 -> tampilGagal("Mesin cuci tidak ditemukan.\nPastikan HP & mesin cuci di WiFi yang sama.")
                        1 -> {
                            // Cuma 1 mesin: langsung buka otomatis
                            val espIp = daftarMesin.keys.first()
                            layoutStatus.visibility = View.GONE
                            webView.visibility = View.VISIBLE
                            webView.loadUrl("http://$espIp")
                        }
                        else -> {
                            // Lebih dari 1 mesin: tampilkan popup pilihan
                            progressBar.visibility = View.GONE
                            btnRetry.visibility = View.VISIBLE
                            txtStatus.text = "Ditemukan ${daftarMesin.size} mesin cuci:"

                            val ipList = daftarMesin.keys.toList()
                            val labelList = ipList.map { ip -> "${daftarMesin[ip]}\n($ip)" }.toTypedArray()

                            AlertDialog.Builder(this)
                                .setTitle("Pilih Mesin Cuci")
                                .setItems(labelList) { _, which ->
                                    val espIp = ipList[which]
                                    layoutStatus.visibility = View.GONE
                                    webView.visibility = View.VISIBLE
                                    webView.loadUrl("http://$espIp")
                                }
                                .setNegativeButton("Cari Ulang") { _, _ -> cariEspUdp() }
                                .show()
                        }
                    }
                }

            } catch (e: Exception) {
                tampilGagal("Gagal: ${e.javaClass.simpleName}\n${e.message ?: "Timeout / tidak ada balasan"}")
            } finally {
                socket?.close()
                if (lock.isHeld) {
                    lock.release()
                }
            }
        }
    }

    private fun tampilGagal(pesan: String) {
        runOnUiThread {
            progressBar.visibility = View.GONE
            btnRetry.visibility = View.VISIBLE
            txtStatus.text = pesan
        }
    }

    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}
