package com.kaykyferro.lanpartyaudio

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.kaykyferro.lanpartyaudio.audio.AudioPlaybackService
import com.kaykyferro.lanpartyaudio.party.PartyHost
import com.kaykyferro.lanpartyaudio.party.PartyClient
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var hostButton: Button
    private lateinit var joinButton: Button
    private lateinit var addressInput: EditText
    private var host: PartyHost? = null
    private var client: PartyClient? = null

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) startHosting(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 36)
            setBackgroundColor(0xFF101116.toInt())
        }
        val title = TextView(this).apply {
            text = "LANParty Audio"
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
        }
        status = TextView(this).apply {
            text = "Pronto para criar ou entrar em uma Party."
            textSize = 15f
            setTextColor(0xFFB7BBC7.toInt())
            setPadding(0, 24, 0, 24)
        }
        hostButton = Button(this).apply {
            text = "CRIAR PARTY"
            setOnClickListener { audioPicker.launch(arrayOf("audio/*")) }
        }
        addressInput = EditText(this).apply {
            hint = "IP do anfitrião (ex.: 192.168.1.10)"
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9296A3.toInt())
        }
        joinButton = Button(this).apply {
            text = "ENTRAR NA PARTY"
            setOnClickListener { joinParty() }
        }
        root.addView(title)
        root.addView(status)
        root.addView(hostButton, matchWrap())
        root.addView(addressInput, matchWrap())
        root.addView(joinButton, matchWrap())
        setContentView(root)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = 12 }

    private fun startHosting(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Alguns provedores não oferecem permissão persistente.
        }
        Thread {
            try {
                val server = PartyHost(this, uri)
                server.start()
                host = server
                val ip = localIpv4() ?: "IP indisponível"
                runOnUiThread {
                    status.text = "Party ativa\nEndereço: $ip\nPorta: ${PartyHost.PORT}\nAguardando participantes…"
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Não foi possível criar a Party: ${e.message}" }
            }
        }.start()
    }

    private fun joinParty() {
        val address = addressInput.text.toString().trim()
        if (address.isBlank()) {
            status.text = "Informe o IP exibido no aparelho anfitrião."
            return
        }
        status.text = "Conectando a $address…"
        Thread {
            try {
                val receiver = PartyClient(this, address, PartyHost.PORT)
                receiver.connectAndPlay()
                client = receiver
                runOnUiThread { status.text = "Conectado à Party de $address. Reprodução ativa." }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Falha ao entrar: ${e.message}" }
            }
        }.start()
    }

    private fun localIpv4(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        host?.close()
        client?.close()
        super.onDestroy()
    }
}
