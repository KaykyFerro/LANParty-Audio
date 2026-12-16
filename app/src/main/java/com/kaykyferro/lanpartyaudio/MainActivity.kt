package com.kaykyferro.lanpartyaudio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.kaykyferro.lanpartyaudio.party.PartyClient
import com.kaykyferro.lanpartyaudio.party.PartyHost
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var addressInput: EditText
    private var host: PartyHost? = null
    private var client: PartyClient? = null

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(::startHosting)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF101116.toInt()
        window.navigationBarColor = 0xFF101116.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 32)
            setBackgroundColor(0xFF101116.toInt())
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.lanparty_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Logo LanParty"
            adjustViewBounds = true
        }
        root.addView(logo, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0
        ).apply {
            weight = 1f
            bottomMargin = 12
        })

        root.addView(TextView(this).apply {
            text = "LanParty"
            textSize = 25f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        })

        status = TextView(this).apply {
            text = "Crie uma Party ou entre em uma sala na mesma rede Wi-Fi."
            textSize = 14f
            setTextColor(0xFFB7BBC7.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 18)
        }
        root.addView(status)

        root.addView(Button(this).apply {
            text = "CRIAR PARTY"
            setOnClickListener { audioPicker.launch(arrayOf("audio/*")) }
        }, matchWrap())

        addressInput = EditText(this).apply {
            hint = "IP do anfitrião (ex.: 192.168.1.10)"
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9296A3.toInt())
        }
        root.addView(addressInput, matchWrap())

        root.addView(Button(this).apply {
            text = "ENTRAR NA PARTY"
            setOnClickListener { joinParty() }
        }, matchWrap())

        setContentView(root)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = 10 }

    private fun startHosting(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // O provedor pode oferecer apenas acesso temporário.
        }
        status.text = "Iniciando Party..."
        Thread {
            try {
                val server = PartyHost(this, uri)
                server.start()
                host = server
                val ip = localIpv4() ?: "IP não identificado"
                runOnUiThread {
                    status.text = "Party ativa\nEndereço: $ip\nPorta: ${PartyHost.PORT}\nAguardando participantes."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Erro ao criar Party: ${e.message}" }
            }
        }.start()
    }

    private fun joinParty() {
        val address = addressInput.text.toString().trim()
        if (address.isBlank()) {
            status.text = "Informe o IP do anfitrião."
            return
        }
        status.text = "Conectando a $address..."
        Thread {
            try {
                val receiver = PartyClient(address, PartyHost.PORT)
                client = receiver
                receiver.connectAndPlay()
            } catch (e: Exception) {
                runOnUiThread { status.text = "Falha na conexão: ${e.message}" }
            }
        }.start()
    }

    private fun localIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (_: Exception) { null }

    override fun onDestroy() {
        host?.close()
        client?.close()
        super.onDestroy()
    }
}
