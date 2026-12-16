package com.kaykyferro.lanpartyaudio

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.kaykyferro.lanpartyaudio.audio.AudioPlaybackService
import com.kaykyferro.lanpartyaudio.party.ConnectedPartyDevice
import com.kaykyferro.lanpartyaudio.party.DiscoveredParty
import com.kaykyferro.lanpartyaudio.party.PartyBrowser
import com.kaykyferro.lanpartyaudio.party.PartyClient
import com.kaykyferro.lanpartyaudio.party.PartyHost
import com.kaykyferro.lanpartyaudio.party.PartySession
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var ipText: TextView
    private lateinit var addressInput: EditText
    private lateinit var partyResults: LinearLayout
    private lateinit var participantsTitle: TextView
    private lateinit var participantsList: LinearLayout

    private var host: PartyHost? = null
    private var client: PartyClient? = null
    private var isSearching = false
    private var isJoining = false
    private var removePartyObserver: (() -> Unit)? = null

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(::startHostingFile)
    }

    private val capturePermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            startLiveParty(result.resultCode, data)
        } else {
            status.text = "Captura cancelada. Autorize a captura de áudio para iniciar a Party."
        }
    }

    private val recordAudioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCaptureConsent()
        } else {
            status.text = "Permissão RECORD_AUDIO negada. Ela é exigida pelo Android para captura de reprodução interna; o microfone não é usado."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF101116.toInt()
        window.navigationBarColor = 0xFF101116.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 28)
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
            140.dp()
        ).apply { bottomMargin = 8.dp() })

        root.addView(TextView(this).apply {
            text = "LanParty"
            textSize = 25f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        })

        ipText = TextView(this).apply {
            textSize = 16f
            setTextColor(0xFFDEB7FF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 4)
        }
        root.addView(ipText)

        root.addView(Button(this).apply {
            text = "COPIAR MEU IP"
            setOnClickListener { copyIp() }
        }, matchWrap())

        status = TextView(this).apply {
            text = "Crie uma Party ou procure salas disponíveis na mesma rede Wi-Fi."
            textSize = 14f
            setTextColor(0xFFB7BBC7.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 12)
        }
        root.addView(status)

        participantsTitle = TextView(this).apply {
            text = "APARELHOS CONECTADOS (0)"
            textSize = 14f
            setTextColor(0xFFDEB7FF.toInt())
            setPadding(0, 8, 0, 6)
        }
        root.addView(participantsTitle)

        participantsList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(participantsList, matchWrap())
        renderParticipants(emptyList())

        root.addView(Button(this).apply {
            text = "CRIAR PARTY • TRANSMITIR ÁUDIO DO APARELHO"
            setOnClickListener { requestLiveCapture() }
        }, matchWrap())

        root.addView(Button(this).apply {
            text = "TRANSMITIR ARQUIVO LOCAL"
            setOnClickListener { audioPicker.launch(arrayOf("audio/*")) }
        }, matchWrap())

        root.addView(Button(this).apply {
            text = "ENCONTRAR PARTY NA REDE"
            setOnClickListener { findParties() }
        }, matchWrap())

        partyResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 4)
        }
        root.addView(partyResults, matchWrap())

        addressInput = EditText(this).apply {
            hint = "IP do anfitrião (ex.: 192.168.1.10)"
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9296A3.toInt())
        }
        root.addView(addressInput, matchWrap())

        root.addView(Button(this).apply {
            text = "ENTRAR PELO IP"
            setOnClickListener { joinParty() }
        }, matchWrap())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
        refreshIp()
    }

    override fun onStart() {
        super.onStart()
        removePartyObserver = PartySession.observe { snapshot ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                snapshot.status?.let { status.text = it }
                renderParticipants(snapshot.devices)
            }
        }
    }

    override fun onStop() {
        removePartyObserver?.invoke()
        removePartyObserver = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::ipText.isInitialized) refreshIp()
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = 6.dp() }

    private fun renderParticipants(devices: List<ConnectedPartyDevice>) {
        if (!::participantsList.isInitialized) return
        participantsTitle.text = "APARELHOS CONECTADOS (${devices.size})"
        participantsList.removeAllViews()

        if (devices.isEmpty()) {
            participantsList.addView(TextView(this).apply {
                text = "Nenhum aparelho conectado ainda."
                textSize = 13f
                setTextColor(0xFF9296A3.toInt())
                setPadding(8, 4, 8, 10)
            })
            return
        }

        devices.forEach { device ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(12, 10, 12, 10)
                setBackgroundColor(0xFF1B1B25.toInt())
            }

            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val details = TextView(this).apply {
                text = "${device.name}\n${device.address}"
                textSize = 14f
                setTextColor(0xFFFFFFFF.toInt())
            }
            header.addView(details, LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ))
            header.addView(Button(this).apply {
                text = "REMOVER"
                setOnClickListener { PartySession.disconnectDevice(device.id) }
            })
            card.addView(header)

            val volumeLabel = TextView(this).apply {
                text = "Volume deste aparelho: ${device.volume}%"
                textSize = 12f
                setTextColor(0xFFB7BBC7.toInt())
                setPadding(0, 6, 0, 0)
            }
            card.addView(volumeLabel)

            card.addView(SeekBar(this).apply {
                max = 100
                progress = device.volume
                contentDescription = "Volume de ${device.name}"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        volumeLabel.text = "Volume deste aparelho: ${progress}%"
                        if (fromUser) PartySession.setDeviceVolume(device.id, progress)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            })

            participantsList.addView(card, matchWrap())
        }
    }

    private fun requestLiveCapture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            status.text = "Captura de áudio de outros apps exige Android 10 ou superior. Use transmitir arquivo local."
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "O Android exige RECORD_AUDIO para autorizar a captura de reprodução. O LanParty não usa o microfone: transmite o áudio interno permitido pelo app que está tocando."
            recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        launchCaptureConsent()
    }

    private fun launchCaptureConsent() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        status.text = "Aguardando autorização do Android para capturar o áudio reproduzido no aparelho. Não é gravação do microfone."
        capturePermission.launch(manager.createScreenCaptureIntent())
    }

    private fun startLiveParty(resultCode: Int, data: Intent) {
        try {
            val serviceIntent = Intent(this, AudioPlaybackService::class.java).apply {
                action = AudioPlaybackService.ACTION_START_CAPTURE
                putExtra(AudioPlaybackService.EXTRA_RESULT_CODE, resultCode)
                putExtra(AudioPlaybackService.EXTRA_PROJECTION_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            status.text = "Iniciando a Party e preparando o servidor de áudio..."
        } catch (e: Exception) {
            status.text = "Não foi possível iniciar a transmissão: ${e.message}"
        }
    }

    private fun startHostingFile(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // O provedor pode oferecer apenas acesso temporário.
        }
        status.text = "Iniciando transmissão do arquivo..."
        Thread {
            try {
                val server = PartyHost(this, uri)
                server.start()
                host = server
            } catch (e: Exception) {
                runOnUiThread { status.text = "Erro ao criar Party: ${e.message}" }
            }
        }.start()
    }

    private fun findParties() {
        if (isSearching) return
        isSearching = true
        partyResults.removeAllViews()
        status.text = "Procurando Parties na rede local por até 5 segundos..."

        Thread {
            val result = runCatching { PartyBrowser.find(this, 5_000L) }

            runOnUiThread {
                isSearching = false
                partyResults.removeAllViews()
                result.fold(
                    onSuccess = { parties ->
                        if (parties.isEmpty()) {
                            status.text = "Nenhuma Party encontrada. Confira o Wi-Fi e o isolamento de clientes do roteador."
                        } else {
                            status.text = "${parties.size} Party(s) encontrada(s) na rede."
                            parties.forEach { addPartyResult(it) }
                        }
                    },
                    onFailure = { error ->
                        status.text = "Falha na busca de Parties: ${error.message ?: "erro desconhecido"}"
                    }
                )
            }
        }.start()
    }

    private fun addPartyResult(party: DiscoveredParty) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10, 8, 4, 8)
            setBackgroundColor(0xFF1B1B25.toInt())
        }
        val details = TextView(this).apply {
            text = "${party.name}\n${party.address}:${party.port}"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(4, 0, 8, 0)
        }
        row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Button(this).apply {
            text = "ENTRAR"
            setOnClickListener {
                addressInput.setText("${party.address}:${party.port}")
                joinParty()
            }
        })
        partyResults.addView(row, matchWrap())
    }

    private fun joinParty() {
        if (isJoining) {
            status.text = "Aguarde a tentativa atual de conexão terminar."
            return
        }

        val enteredAddress = addressInput.text.toString().trim()
        if (enteredAddress.isBlank()) {
            status.text = "Escolha uma Party encontrada ou informe o IP do anfitrião."
            return
        }

        val addressParts = enteredAddress.split(":")
        val hostAddress = addressParts.first().trim()
        val port = addressParts.getOrNull(1)?.toIntOrNull() ?: PartyHost.PORT
        if (hostAddress.isBlank() || port !in 1..65535) {
            status.text = "Endereço inválido. Use IP ou IP:porta."
            return
        }

        client?.close()
        isJoining = true
        status.text = "Conectando a ${hostAddress}:${port}..."
        val receiver = PartyClient(hostAddress, port)
        client = receiver

        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { Build.DEVICE }
        Thread {
            try {
                receiver.connectAndPlay(
                    deviceName = deviceName,
                    onConnected = {
                        runOnUiThread {
                            if (client === receiver && !isFinishing && !isDestroyed) {
                                isJoining = false
                                status.text = "Conectado ao anfitrião ${hostAddress}. Recebendo áudio."
                            }
                        }
                    },
                    onDisconnected = { reason ->
                        runOnUiThread {
                            if (client === receiver && !isFinishing && !isDestroyed) {
                                client = null
                                isJoining = false
                                status.text = "Desconectado: ${reason}"
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                runOnUiThread {
                    if (client === receiver && !isFinishing && !isDestroyed) {
                        client = null
                        isJoining = false
                        status.text = "Falha na conexão: ${e.message ?: "não foi possível conectar"}"
                    }
                }
            } finally {
                runOnUiThread {
                    if (client === receiver && isJoining) isJoining = false
                }
            }
        }.apply {
            name = "LanParty-connect"
            isDaemon = true
            start()
        }
    }

    private fun refreshIp() {
        val ip = localIpv4()
        ipText.text = if (ip != null) "IP DESTA REDE WI-FI\n$ip:${PartyHost.PORT}"
            else "IP DESTA REDE WI-FI\nConecte-se ao Wi-Fi"
    }

    private fun copyIp() {
        val ip = localIpv4()
        if (ip == null) {
            status.text = "Nenhum IP local encontrado. Conecte-se à rede Wi-Fi."
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("IP LanParty", "$ip:${PartyHost.PORT}"))
        status.text = "Endereço $ip:${PartyHost.PORT} copiado."
    }

    private fun localIpv4(): String? = try {
        val interfaces = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan", true) || it.name.startsWith("wifi", true) || it.name.startsWith("ap", true)) }
        interfaces.flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
            ?: NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun", true) && !it.name.startsWith("rmnet", true) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }
                ?.hostAddress
    } catch (_: Exception) { null }

    override fun onDestroy() {
        removePartyObserver?.invoke()
        removePartyObserver = null
        host?.close()
        client?.close()
        super.onDestroy()
    }
}
