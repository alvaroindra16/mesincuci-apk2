package com.mesincuci.app

import android.annotation.SuppressLint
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

    private fun cariEspUdp() {
        layoutStatus.visibility = View.VISIBLE
        webView.visibility = View.GONE
        progressBar.visibility = View.VISIBLE
        btnRetry.visibility = View.GONE
        txtStatus.text = "Mencari Mesin Cuci di WiFi..."

        thread {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(udpPort)
                socket.broadcast = true
                socket.soTimeout = 3500

                val sendData = discoverMsg.toByteArray()
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                val sendPacket = DatagramPacket(sendData, sendData.size, broadcastAddr, udpPort)
                socket.send(sendPacket)

                val recvBuf = ByteArray(128)
                val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                socket.receive(recvPacket)

                val response = String(recvPacket.data, 0, recvPacket.length).trim()
                if (response.startsWith("MESINCUCI_IP:")) {
                    val espIp = response.removePrefix("MESINCUCI_IP:").trim()
                    runOnUiThread {
                        layoutStatus.visibility = View.GONE
                        webView.visibility = View.VISIBLE
                        webView.loadUrl("http://$espIp")
                    }
                } else {
                    tampilGagal("Respon tidak dikenali:\n$response")
                }
            } catch (e: Exception) {
                tampilGagal("Mesin cuci tidak ditemukan.\nPastikan HP & mesin cuci terhubung ke WiFi yang sama.")
            } finally {
                socket?.close()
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
