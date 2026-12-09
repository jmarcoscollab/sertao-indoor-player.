package com.sertaoindoor.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout

class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val supabaseUrl =
        "https://epptcultindwvzcbltgw.supabase.co"

    private val supabaseAnonKey =
        "sb_publishable_bqXmr5LMfG9EpNRGUVok7A_hoZ0DbBe"

    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var imageView: ImageView
    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var activationPanel: LinearLayout
    private lateinit var codeInput: EditText
    private lateinit var activateButton: Button

    private var exoPlayer: ExoPlayer? = null
    private var deviceToken: String? = null
    private var playlist = JSONArray()
    private var currentIndex = 0
    private var imageTimer: Runnable? = null
    private var lastPlaylistSignature = ""

    private val pollInterval = 60_000L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        createInterface()

        deviceToken = getSharedPreferences(
            "sertao_indoor", MODE_PRIVATE
        ).getString("device_token", null)

        if (!deviceToken.isNullOrEmpty()) {
            activationPanel.visibility = View.GONE
            status.text = "TV ativada. Conectando..."
            startPlayer()
        }
    }

    private fun createInterface() {
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        imageView = ImageView(this).apply {
            visibility = View.GONE
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }

        webView = WebView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val scheme = request?.url?.scheme?.lowercase()
                    return scheme != "http" && scheme != "https"
                }
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                    if (request?.isForMainFrame == true) {
                        status.text = "Erro ao abrir página: ${error?.description ?: "falha de conexão"}"
                        status.visibility = View.VISIBLE
                        handler.postDelayed({ nextMedia() }, 3000)
                    }
                }
            }
        }

        playerView = PlayerView(this).apply {
            visibility = View.GONE
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
        }

        root.addView(
            imageView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(webView,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT))

        root.addView(
            playerView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        status = TextView(this).apply {
            text = "Aguardando ativação"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(12, 8, 12, 8)
            background = ColorDrawable(0x99000000.toInt())
        }

        val statusParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )

        root.addView(status, statusParams)

        activationPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 30, 40, 30)
            setBackgroundColor(0xFF101820.toInt())
        }

        val title = TextView(this).apply {
            text = "SERTÃO INDOOR"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Player de anúncios"
            textSize = 17f
            setTextColor(0xFFFFC107.toInt())
            gravity = Gravity.CENTER
        }

        codeInput = EditText(this).apply {
            hint = "Digite o código de ativação"
            textSize = 20f
            gravity = Gravity.CENTER
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFFBBBBBB.toInt())
        }

        activateButton = Button(this).apply {
            text = "ATIVAR TV"
            textSize = 18f
            setOnClickListener {
                activateDevice()
            }
        }

        activationPanel.addView(title)
        activationPanel.addView(subtitle)
        activationPanel.addView(codeInput)
        activationPanel.addView(activateButton)

        val panelParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )

        root.addView(activationPanel, panelParams)

        setContentView(root)
    }

    private fun activateDevice() {
        val code = codeInput.text.toString().trim()

        if (code.isEmpty()) {
            status.text = "Digite o código de ativação."
            return
        }

        activateButton.isEnabled = false
        status.text = "Conectando ao servidor..."

        executor.execute {
            try {
                val connection = URL(
                    "$supabaseUrl/functions/v1/dynamic-processor"
                ).openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type", "application/json"
                )

                val body = JSONObject()
                    .put("activation_code", code)
                    .toString()

                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }

                val responseCode = connection.responseCode

                val stream = if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                        ?: throw Exception("Erro HTTP: $responseCode")
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                connection.disconnect()

                if (responseCode !in 200..299) {
                    throw Exception(
                        JSONObject(response).optString(
                            "error",
                            "Código inválido ou erro no servidor."
                        )
                    )
                }

                val result = JSONObject(response)
                val token = result.optString("device_token", "")

                if (token.isEmpty()) {
                    throw Exception(
                        "O servidor não retornou o token da TV."
                    )
                }

                getSharedPreferences(
                    "sertao_indoor", MODE_PRIVATE
                ).edit()
                    .putString("device_token", token)
                    .putString(
                        "device_id",
                        result.optString("device_id", "")
                    )
                    .apply()

                runOnUiThread {
                    deviceToken = token
                    activationPanel.visibility = View.GONE
                    status.text = "TV ativada. Carregando anúncios..."
                    startPlayer()
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Erro: ${e.message}"
                    activateButton.isEnabled = true
                }
            }
        }
    }

    private fun startPlayer() {
        if (deviceToken.isNullOrEmpty()) return

        status.text = "Buscando programação..."
        status.visibility = View.VISIBLE

        loadPlaylist()
        schedulePolling()
    }

    private fun schedulePolling() {
        handler.removeCallbacksAndMessages(null)

        handler.postDelayed(object : Runnable {
            override fun run() {
                loadPlaylist()
                handler.postDelayed(this, pollInterval)
            }
        }, pollInterval)
    }

    private fun loadPlaylist() {
        val token = deviceToken ?: return

        executor.execute {
            try {
                val connection = URL(
                    "$supabaseUrl/functions/v1/device-playlist"
                ).openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 30000

                connection.setRequestProperty(
                    "Authorization", "Bearer $token"
                )

                connection.setRequestProperty(
                    "apikey", supabaseAnonKey
                )

                val responseCode = connection.responseCode

                val stream = if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                        ?: throw Exception("Erro HTTP: $responseCode")
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                connection.disconnect()

                if (responseCode !in 200..299) {
                    throw Exception(
                        JSONObject(response).optString(
                            "error", "Erro ao buscar programação"
                        )
                    )
                }

                val result = JSONObject(response)
                val newPlaylist = result.optJSONArray("playlist")
                    ?: JSONArray()

                val device = result.optJSONObject("device")

                val orientation = device?.optString(
                    "orientation", "landscape"
                ) ?: "landscape"

                val signature = newPlaylist.toString()

                runOnUiThread {
                    applyOrientation(orientation)

                    if (signature != lastPlaylistSignature) {
                        lastPlaylistSignature = signature
                        playlist = newPlaylist
                        currentIndex = 0

                        if (playlist.length() > 0) {
                            playCurrent()
                        } else {
                            showEmptyPlaylist()
                        }
                    } else if (playlist.length() == 0) {
                        showEmptyPlaylist()
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Erro de conexão: ${e.message}"
                    status.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun applyOrientation(orientation: String) {
        requestedOrientation = when (orientation.lowercase()) {
            "vertical", "portrait" ->
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

            else ->
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun showEmptyPlaylist() {
        stopCurrentMedia()
        status.text = "Nenhum anúncio na programação."
        status.visibility = View.VISIBLE
    }

    private fun stopCurrentMedia() {
        imageTimer?.let {
            handler.removeCallbacks(it)
        }
        imageTimer = null

        // Reaproveita o player para reduzir o intervalo entre vídeos.
        exoPlayer?.let {
            it.stop()
            it.clearMediaItems()
        }

        playerView.visibility = View.GONE
        webView.stopLoading()
        webView.visibility = View.GONE

        imageView.setImageDrawable(null)
        imageView.visibility = View.GONE
    }

    private fun playCurrent() {
        if (playlist.length() == 0) {
            showEmptyPlaylist()
            return
        }

        if (currentIndex >= playlist.length()) {
            currentIndex = 0
        }

        val item = playlist.optJSONObject(currentIndex)

        if (item == null) {
            nextMedia()
            return
        }

        val mediaUrl = item.optString("media_url", "")
        val mediaType = item.optString("media_type", "")
        val title = item.optString("title", "Anúncio")
        val duration = item.optInt("duration_seconds", 10)
            .coerceAtLeast(1)

        if (mediaUrl.isEmpty() && mediaType.lowercase() != "weather") {
            status.text = "Mídia sem endereço: $title"
            status.visibility = View.VISIBLE
            nextMedia()
            return
        }

        // Esconde o nome e a barra inferior durante os anúncios.
        status.visibility = View.GONE

        stopCurrentMedia()

        when (mediaType.lowercase()) {
            "image" -> playImage(mediaUrl, duration)
            "video" -> playVideo(mediaUrl)
            "web" -> playWeb(item.optString("web_url", mediaUrl), duration)
            "weather" -> playWeather(duration)
            else -> nextMedia()
        }
    }

    private fun playImage(mediaUrl: String, duration: Int) {
        val token = deviceToken ?: return

        executor.execute {
            try {
                val connection = URL(mediaUrl)
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 60000

                connection.setRequestProperty(
                    "Authorization", "Bearer $token"
                )

                connection.setRequestProperty(
                    "apikey", supabaseAnonKey
                )

                val responseCode = connection.responseCode

                if (responseCode !in 200..299) {
                    throw Exception(
                        "Erro ao baixar imagem: $responseCode"
                    )
                }

                val bitmap = connection.inputStream.use {
                    BitmapFactory.decodeStream(it)
                }

                connection.disconnect()

                if (bitmap == null) {
                    throw Exception("Não foi possível abrir a imagem.")
                }

                runOnUiThread {
                    imageView.setImageBitmap(bitmap)
                    imageView.visibility = View.VISIBLE
                    status.visibility = View.GONE

                    val timer = Runnable {
                        nextMedia()
                    }

                    imageTimer = timer
                    handler.postDelayed(
                        timer, duration * 1000L
                    )
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Erro na imagem: ${e.message}"
                    status.visibility = View.VISIBLE

                    handler.postDelayed({
                        nextMedia()
                    }, 3000)
                }
            }
        }
    }

    private fun playWeb(pageUrl: String, duration: Int) {
        val parsed = try { java.net.URL(pageUrl) } catch (_: Exception) { null }
        if (parsed == null || (parsed.protocol != "http" && parsed.protocol != "https")) { status.text="Endereço de site inválido.";status.visibility=View.VISIBLE;handler.postDelayed({nextMedia()},2000);return }
        imageView.visibility=View.GONE;playerView.visibility=View.GONE;webView.visibility=View.VISIBLE;status.visibility=View.GONE
        webView.loadUrl(pageUrl)
        val timer=Runnable{nextMedia()};imageTimer=timer;handler.postDelayed(timer,duration*1000L)
    }

    private fun playWeather(duration: Int) {
        imageView.visibility=View.GONE;playerView.visibility=View.GONE;webView.visibility=View.VISIBLE;status.visibility=View.GONE
        val html = String(
            android.util.Base64.decode("PCFkb2N0eXBlIGh0bWw+PGh0bWwgbGFuZz0icHQtQlIiPjxoZWFkPjxtZXRhIG5hbWU9InZpZXdwb3J0IiBjb250ZW50PSJ3aWR0aD1kZXZpY2Utd2lkdGgsaW5pdGlhbC1zY2FsZT0xIj48bWV0YSBjaGFyc2V0PSJ1dGYtOCI+PHN0eWxlPgoqe2JveC1zaXppbmc6Ym9yZGVyLWJveH1ib2R5e21hcmdpbjowO2NvbG9yOndoaXRlO2ZvbnQtZmFtaWx5OkFyaWFsO2JhY2tncm91bmQ6bGluZWFyLWdyYWRpZW50KDEzNWRlZywjMTAyODNiLCMxNzZiODMpfS5zY3JlZW57bWluLWhlaWdodDoxMDB2aDtkaXNwbGF5OmZsZXg7ZmxleC1kaXJlY3Rpb246Y29sdW1uO2FsaWduLWl0ZW1zOmNlbnRlcjtqdXN0aWZ5LWNvbnRlbnQ6Y2VudGVyO3BhZGRpbmc6NHZoIDV2d30ucGxhY2V7Zm9udC1zaXplOjMuMnZ3O2xldHRlci1zcGFjaW5nOi4wOGVtO3RleHQtdHJhbnNmb3JtOnVwcGVyY2FzZX0udGVtcHtmb250LXNpemU6MTl2dztmb250LXdlaWdodDpib2xkO2xpbmUtaGVpZ2h0OjEuMDU7bWFyZ2luOjF2aH0uZGVzY3tmb250LXNpemU6M3Z3fS5ncmlke2Rpc3BsYXk6ZmxleDtnYXA6MnZ3O21hcmdpbi10b3A6NXZoO3dpZHRoOjEwMCU7anVzdGlmeS1jb250ZW50OmNlbnRlcn0udGlsZXtiYWNrZ3JvdW5kOiNmZmZmZmYyMDtib3JkZXI6MXB4IHNvbGlkICNmZmZmZmYzMDtib3JkZXItcmFkaXVzOjE4cHg7cGFkZGluZzoyLjV2aCAydnc7dGV4dC1hbGlnbjpjZW50ZXI7bWluLXdpZHRoOjIydnd9LmxhYmVse2ZvbnQtc2l6ZToxLjh2d30udmFsdWV7Zm9udC1zaXplOjMuMnZ3O2ZvbnQtd2VpZ2h0OmJvbGQ7bWFyZ2luLXRvcDoxdmh9LnVwZGF0ZWR7Zm9udC1zaXplOjEuNXZ3O21hcmdpbi10b3A6M3ZofTwvc3R5bGU+PC9oZWFkPjxib2R5PjxtYWluIGNsYXNzPSJzY3JlZW4iPjxkaXYgY2xhc3M9InBsYWNlIj5MYWdvYSBHcmFuZGUgwrcgUGVybmFtYnVjbzwvZGl2PjxkaXYgY2xhc3M9InRlbXAiIGlkPSJ0ZW1wIj4tLcKwPC9kaXY+PGRpdiBjbGFzcz0iZGVzYyIgaWQ9ImRlc2MiPkNhcnJlZ2FuZG8gcHJldmlzw6NvIGRvIHRlbXBvLi4uPC9kaXY+PGRpdiBjbGFzcz0iZ3JpZCI+PGRpdiBjbGFzcz0idGlsZSI+PGRpdiBjbGFzcz0ibGFiZWwiPlNlbnNhw6fDo28gdMOpcm1pY2E8L2Rpdj48ZGl2IGNsYXNzPSJ2YWx1ZSIgaWQ9ImZlZWxzIj4tLcKwPC9kaXY+PC9kaXY+PGRpdiBjbGFzcz0idGlsZSI+PGRpdiBjbGFzcz0ibGFiZWwiPlVtaWRhZGU8L2Rpdj48ZGl2IGNsYXNzPSJ2YWx
