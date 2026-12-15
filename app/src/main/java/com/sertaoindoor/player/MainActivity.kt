package com.sertaoindoor.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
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
    private var webView: WebView? = null
    private lateinit var status: TextView
    private lateinit var activationPanel: LinearLayout
    private lateinit var codeInput: EditText
    private lateinit var activateButton: Button

    // Player de vídeo atual
    private var exoPlayer: ExoPlayer? = null

    // Player do próximo vídeo
    private var nextVideoPlayer: ExoPlayer? = null

    private var deviceToken: String? = null
    private var playlist = JSONArray()
    private var currentIndex = 0

    private var imageTimer: Runnable? = null
    private var lastPlaylistSignature = ""

    // Próxima imagem carregada antecipadamente
    private var preloadedBitmap: Bitmap? = null
    private var preloadedImageIndex = -1

    // Índice do próximo vídeo preparado
    private var preloadedVideoIndex = -1

    private var playbackGeneration = 0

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

                        clearPreloadedMedia()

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

    // Remove somente os conteúdos que estavam pré-carregados.
    private fun clearPreloadedMedia() {
        nextVideoPlayer?.release()
        nextVideoPlayer = null

        preloadedVideoIndex = -1
        preloadedBitmap = null
        preloadedImageIndex = -1
    }

    private fun showEmptyPlaylist() {
        stopCurrentMedia()
        clearPreloadedMedia()

        status.text = "Nenhum anúncio na programação."
        status.visibility = View.VISIBLE
    }

    private fun stopCurrentMedia() {
        imageTimer?.let {
            handler.removeCallbacks(it)
        }

        imageTimer = null

        exoPlayer?.let {
            playerView.player = null
            it.release()
        }

        exoPlayer = null

        playerView.visibility = View.GONE

        imageView.setImageDrawable(null)
        imageView.visibility = View.GONE

        webView?.let { view ->
            root.removeView(view)
            view.stopLoading()
            view.loadUrl("about:blank")
            view.removeAllViews()
            view.destroy()
        }
        webView = null
    }

    private fun playCurrent() {
        if (playlist.length() == 0) {
            showEmptyPlaylist()
            return
        }

        if (currentIndex >= playlist.length()) {
            currentIndex = 0
        }

        playbackGeneration++

        val generation = playbackGeneration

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

        if (mediaUrl.isEmpty()) {
            status.text = "Mídia sem endereço: $title"
            status.visibility = View.VISIBLE

            handler.postDelayed({
                if (generation == playbackGeneration) {
                    nextMedia()
                }
            }, 1000)

            return
        }
                status.visibility = View.GONE

        stopCurrentMedia()

        val normalizedType = mediaType.trim().lowercase()
        when {
            normalizedType == "image" || normalizedType.startsWith("image/") ->
                playImage(mediaUrl, duration, generation)
            isVideoMedia(normalizedType, mediaUrl) ->
                playVideo(mediaUrl)
            normalizedType in listOf("website", "site", "web", "url", "html") ->
                playWebsite(mediaUrl, duration, generation)
            else -> {
                status.text = "Tipo de anúncio não suportado: ${mediaType.ifBlank { "vazio" }}"
                status.visibility = View.VISIBLE
                handler.postDelayed({
                    if (generation == playbackGeneration) nextMedia()
                }, 2000)
            }
        }
    }

    // Exibe um site dentro do próprio player da TV Box.
    private fun playWebsite(
        siteUrl: String,
        duration: Int,
        generation: Int
    ) {
        val parsed = try {
            URL(siteUrl)
        } catch (_: Exception) {
            null
        }

        if (parsed == null ||
            (parsed.protocol != "http" && parsed.protocol != "https")
        ) {
            status.text = "Endereço de site inválido."
            status.visibility = View.VISIBLE
            handler.postDelayed({
                if (generation == playbackGeneration) nextMedia()
            }, 2000)
            return
        }

        val browser = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (generation == playbackGeneration) {
                        status.visibility = View.GONE
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true &&
                        generation == playbackGeneration
                    ) {
                        status.text = "Não foi possível carregar o site."
                        status.visibility = View.VISIBLE
                    }
                }
            }
            webChromeClient = WebChromeClient()
        }

        webView = browser
        root.addView(
            browser,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        browser.bringToFront()
        status.bringToFront()
        status.text = "Carregando site..."
        status.visibility = View.VISIBLE
        browser.loadUrl(siteUrl)

        preloadNextMedia()

        val timer = Runnable {
            if (generation == playbackGeneration) {
                nextMedia()
            }
        }
        imageTimer = timer
        handler.postDelayed(timer, duration * 1000L)
    }

    // Faz o download de uma imagem. As credenciais da TV são enviadas
    // somente quando o endereço pertence ao Supabase.
    private fun downloadBitmap(mediaUrl: String): Bitmap {
        val connection = URL(mediaUrl)
            .openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true

            val host = try {
                URL(mediaUrl).host.lowercase()
            } catch (_: Exception) {
                ""
            }

            if (host == "epptcultindwvzcbltgw.supabase.co" || host.endsWith(".supabase.co")) {
                val token = deviceToken
                    ?: throw Exception("TV não ativada.")
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("apikey", supabaseAnonKey)
            }

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw Exception("Erro ao baixar imagem: HTTP $responseCode")
            }

            val bitmap = connection.inputStream.use {
                BitmapFactory.decodeStream(it)
            }

            return bitmap
                ?: throw Exception("O endereço não retornou uma imagem válida.")
        } finally {
            connection.disconnect()
        }
    }

    private fun playImage(
        mediaUrl: String,
        duration: Int,
        generation: Int
    ) {
        // Verifica se a imagem já foi carregada antecipadamente.
        val cachedBitmap =
            if (preloadedImageIndex == currentIndex) {
                preloadedBitmap
            } else {
                null
            }

        if (cachedBitmap != null) {
            preloadedBitmap = null
            preloadedImageIndex = -1

            showImage(cachedBitmap, duration, generation)
            return
        }

        val imageIndex = currentIndex

        executor.execute {
            try {
                val bitmap = downloadBitmap(mediaUrl)

                runOnUiThread {
                    if (generation != playbackGeneration) {
                        return@runOnUiThread
                    }

                    showImage(bitmap, duration, generation)
                }

            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == playbackGeneration) {
                        status.text = "Erro na imagem: ${e.message}"
                        status.visibility = View.VISIBLE

                        handler.postDelayed({
                            if (generation == playbackGeneration) {
                                nextMedia()
                            }
                        }, 2000)
                    }
                }
            }
        }
    }

    private fun showImage(
        bitmap: Bitmap,
        duration: Int,
        generation: Int
    ) {
        if (generation != playbackGeneration) return

        playerView.visibility = View.GONE

        imageView.setImageBitmap(bitmap)
        imageView.visibility = View.VISIBLE

        status.visibility = View.GONE

        // Enquanto a imagem atual aparece, prepara a próxima.
        preloadNextMedia()

        val timer = Runnable {
            if (generation == playbackGeneration) {
                nextMedia()
            }
        }

        imageTimer = timer

        handler.postDelayed(
            timer,
            duration * 1000L
        )
    }

    // Reconhece os formatos mais comuns enviados pela programação.
    private fun isVideoMedia(mediaType: String, mediaUrl: String): Boolean {
        val type = mediaType.trim().lowercase()
        if (type == "video" || type.startsWith("video/")) return true
        if (type in listOf("mp4", "m4v", "mov", "mkv", "webm", "avi", "mpeg", "mpg")) return true

        // Alguns cadastros guardam o MIME type completo ou uma URL com parâmetros.
        val path = try {
            URL(mediaUrl).path.lowercase()
        } catch (_: Exception) {
            mediaUrl.substringBefore('?').substringBefore('#').lowercase()
        }
        return listOf(".mp4", ".m4v", ".mov", ".mkv", ".webm", ".avi", ".mpeg", ".mpg")
            .any { path.endsWith(it) }
    }

    // Cria e prepara um player de vídeo. O token da TV só é enviado ao Supabase;
    // ele nunca deve ser enviado ao Google Drive ou a outro servidor externo.
    private fun createVideoPlayer(mediaUrl: String): ExoPlayer {
        val headers = mutableMapOf<String, String>()
        val mediaHost = try { URL(mediaUrl).host.lowercase() } catch (_: Exception) { "" }
        if (mediaHost == "epptcultindwvzcbltgw.supabase.co" || mediaHost.endsWith(".supabase.co")) {
            val token = deviceToken ?: throw Exception("TV não ativada.")
            headers["Authorization"] = "Bearer $token"
            headers["apikey"] = supabaseAnonKey
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(60000)

        val mediaSourceFactory =
            DefaultMediaSourceFactory(httpFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()

        player.addListener(object : Player.Listener {

            override fun onPlaybackStateChanged(
                playbackState: Int
            ) {
                if (exoPlayer === player && playbackState == Player.STATE_READY) {
                    status.visibility = View.GONE
                }
                if (
                    playbackState == Player.STATE_ENDED &&
                    exoPlayer === player
                ) {
                    nextMedia()
                }
            }

            override fun onPlayerError(
                error: PlaybackException
            ) {
                // Se o erro ocorreu no player antecipado,
                // descarta-o para tentar carregar novamente.
                if (nextVideoPlayer === player) {
                    nextVideoPlayer = null
                    preloadedVideoIndex = -1
                    player.release()
                    return
                }

                if (exoPlayer === player) {
                    val detail = error.cause?.message ?: error.message ?: "falha de reprodução"
                    status.text = "Não foi possível reproduzir este vídeo: $detail"

                    status.visibility = View.VISIBLE

                    handler.postDelayed({
                        if (exoPlayer === player) {
                            nextMedia()
                        }
                    }, 2000)
                }
            }
        })

        player.setMediaItem(MediaItem.fromUri(mediaUrl))
        player.prepare()

        return player
    }

    private fun playVideo(mediaUrl: String) {
        val index = currentIndex

        try {
            val player = if (
                preloadedVideoIndex == index &&
                nextVideoPlayer != null
            ) {
                val prepared = nextVideoPlayer!!
                nextVideoPlayer = null
                preloadedVideoIndex = -1
                prepared
            } else {
                createVideoPlayer(mediaUrl)
            }

            exoPlayer = player
            imageView.visibility = View.GONE
            playerView.player = player
            playerView.visibility = View.VISIBLE
            status.text = "Carregando vídeo..."
            status.visibility = View.VISIBLE

            player.playWhenReady = true
            preloadNextMedia()

        } catch (e: Exception) {
            status.text = "Erro ao iniciar vídeo: ${e.message}"
            status.visibility = View.VISIBLE

            handler.postDelayed({
                if (exoPlayer == null) {
                    nextMedia()
                }
            }, 2000)
        }
    }

    private fun preloadNextMedia() {
        if (playlist.length() <= 1) return

        val nextIndex = (currentIndex + 1) % playlist.length()
        val item = playlist.optJSONObject(nextIndex) ?: return
        val mediaUrl = item.optString("media_url", "")
        val mediaType = item.optString("media_type", "").lowercase()

        if (mediaUrl.isEmpty()) return

        when {
            mediaType == "image" || mediaType.startsWith("image/") -> {
                nextVideoPlayer?.release()
                nextVideoPlayer = null
                preloadedVideoIndex = -1

                if (preloadedImageIndex == nextIndex &&
                    preloadedBitmap != null
                ) return

                preloadedImageIndex = nextIndex
                preloadedBitmap = null

                executor.execute {
                    try {
                        val bitmap = downloadBitmap(mediaUrl)

                        runOnUiThread {
                            if (currentIndex != nextIndex) {
                                preloadedBitmap = bitmap
                                preloadedImageIndex = nextIndex
                            }
                        }
                    } catch (_: Exception) {
                        runOnUiThread {
                            if (preloadedImageIndex == nextIndex) {
                                preloadedImageIndex = -1
                                preloadedBitmap = null
                            }
                        }
                    }
                }
            }

            isVideoMedia(mediaType, mediaUrl) -> {
                preloadedBitmap = null
                preloadedImageIndex = -1

                if (preloadedVideoIndex == nextIndex &&
                    nextVideoPlayer != null
                ) return

                nextVideoPlayer?.release()
                nextVideoPlayer = null
                preloadedVideoIndex = -1

                try {
                    val preparedPlayer = createVideoPlayer(mediaUrl)
                    nextVideoPlayer = preparedPlayer
                    preloadedVideoIndex = nextIndex
                } catch (_: Exception) {
                    nextVideoPlayer = null
                    preloadedVideoIndex = -1
                }
            }
        }
    }

    private fun nextMedia() {
        if (playlist.length() == 0) {
            showEmptyPlaylist()
            return
        }

        imageTimer?.let {
            handler.removeCallbacks(it)
        }
        imageTimer = null

        currentIndex = (currentIndex + 1) % playlist.length()
        playCurrent()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        imageTimer?.let {
            handler.removeCallbacks(it)
        }
        imageTimer = null

        exoPlayer?.release()
        exoPlayer = null

        nextVideoPlayer?.release()
        nextVideoPlayer = null

        executor.shutdownNow()

        super.onDestroy()
    }
}
