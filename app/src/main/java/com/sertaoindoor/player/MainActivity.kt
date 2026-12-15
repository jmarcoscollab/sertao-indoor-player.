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
import android.graphics.drawable.GradientDrawable
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
    private var weatherPanel: LinearLayout? = null
    private var clockPanel: LinearLayout? = null
    private var emptyPanel: LinearLayout? = null
    private var clockUpdate: Runnable? = null
    private lateinit var status: TextView
    private lateinit var activationPanel: LinearLayout
    private lateinit var codeInput: EditText
    private lateinit var activateButton: Button

    private var exoPlayer: ExoPlayer? = null
    private var preloadedVideoPlayer: ExoPlayer? = null
    @Volatile private var preloadedVideoUrl: String? = null
    private var pendingVideoUrl: String? = null
    private var deviceOrientation: String = "landscape"
    private var deviceToken: String? = null
    private var playlist = JSONArray()
    private var randomPlaylist = JSONArray()
    private var currentIndex = 0
    private var playingRandom = false
    private var adsSinceRandom = 0
    private var lastRandomAt = 0L
    private var lastRandomScheduleId = ""
    private var imageTimer: Runnable? = null
    private var lastPlaylistSignature = ""
    @Volatile private var preloadedImageUrl: String? = null
    @Volatile private var preloadedImageBitmap: android.graphics.Bitmap? = null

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

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    if (view === webView) {
                        displayOnly(webView)
                    }
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                    if (request?.isForMainFrame == true) {
                        status.text = "Erro ao abrir p谩gina: ${error?.description ?: "falha de conex茫o"}"
                        status.visibility = View.VISIBLE
                        handler.postDelayed({ nextMedia() }, 3000)
                    }
                }
            }
        }

        playerView = PlayerView(this).apply {
            visibility = View.GONE
            useController = false
            setKeepContentOnPlayerReset(true)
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
            text = "Aguardando ativa莽茫o"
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
            text = "SERT脙O INDOOR"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Player de an煤ncios"
            textSize = 17f
            setTextColor(0xFFFFC107.toInt())
            gravity = Gravity.CENTER
        }

        codeInput = EditText(this).apply {
            hint = "Digite o c贸digo de ativa莽茫o"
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
            status.text = "Digite o c贸digo de ativa莽茫o."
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
                            "C贸digo inv谩lido ou erro no servidor."
                        )
                    )
                }

                val result = JSONObject(response)
                val token = result.optString("device_token", "")

                if (token.isEmpty()) {
                    throw Exception(
                        "O servidor n茫o retornou o token da TV."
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
                    status.text = "TV ativada. Carregando an煤ncios..."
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

        status.text = "Buscando programa莽茫o..."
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
                            "error", "Erro ao buscar programa莽茫o"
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
                    deviceOrientation = orientation
                    applyOrientation(orientation)

                    if (signature != lastPlaylistSignature) {
                        lastPlaylistSignature = signature
                        preloadedImageBitmap?.recycle()
                        preloadedImageBitmap = null
                        preloadedImageUrl = null
                        playlist = JSONArray()
                        randomPlaylist = JSONArray()
                        for (i in 0 until newPlaylist.length()) {
                            val entry = newPlaylist.optJSONObject(i) ?: continue
                            if (entry.optString("random_mode", "none") != "none") randomPlaylist.put(entry)
                            else playlist.put(entry)
                        }
                        currentIndex = 0
                        playingRandom = false
                        adsSinceRandom = 0
                        lastRandomAt = System.currentTimeMillis()
                        lastRandomScheduleId = ""

                        if (playlist.length() > 0 || randomPlaylist.length() > 0) {
                            playCurrent()
                        } else {
                            showEmptyPlaylist()
                        }
                    } else if (playlist.length() == 0 && randomPlaylist.length() == 0) {
                        showEmptyPlaylist()
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Erro de conex茫o: ${e.message}"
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
        preloadedVideoPlayer?.release()
        preloadedVideoPlayer = null
        preloadedVideoUrl = null
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(12, 22, 35))
            setPadding(24, 24, 24, 24)
        }
        val mark = TextView(this).apply {
            text = "鉁�"
            textSize = 76f
            setTextColor(Color.rgb(242, 145, 48))
            gravity = Gravity.CENTER
        }
        val brand = TextView(this).apply {
            text = "SERT脙O INDOOR"
            textSize = 42f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "SINALIZA脟脙O DIGITAL"
            textSize = 17f
            letterSpacing = 0.22f
            setTextColor(Color.rgb(220, 225, 232))
            gravity = Gravity.CENTER
        }
        panel.addView(mark)
        panel.addView(brand)
        panel.addView(subtitle)
        root.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        emptyPanel = panel
    }

    private fun stopCurrentMedia() {
        imageTimer?.let {
            handler.removeCallbacks(it)
        }
        imageTimer = null

        // Reaproveita o player para reduzir o intervalo entre v铆deos.
        exoPlayer?.let {
            it.stop()
            it.clearMediaItems()
        }

        playerView.visibility = View.GONE
        webView.stopLoading()
        webView.visibility = View.GONE
        weatherPanel?.let { root.removeView(it) }
        weatherPanel = null
        clockUpdate?.let { handler.removeCallbacks(it) }
        clockUpdate = null
        clockPanel?.let { root.removeView(it) }
        clockPanel = null
        emptyPanel?.let { root.removeView(it) }
        emptyPanel = null

        imageView.setImageDrawable(null)
        imageView.visibility = View.GONE
    }

    private fun playCurrent() {
        if (playlist.length() == 0) {
            if (randomPlaylist.length() > 0) {
                playRandomOnly()
            } else {
                showEmptyPlaylist()
            }
            return
        }

        if (currentIndex >= playlist.length()) {
            currentIndex = 0
        }

        val item = playlist.optJSONObject(currentIndex)
        if (item == null) { nextMedia(); return }
        playItem(item)
    }

    // Cancela apenas os temporizadores da m铆dia anterior. A imagem/v铆deo atual
    // continua vis铆vel enquanto o pr贸ximo an煤ncio 茅 carregado.
    private fun prepareNextMedia() {
        imageTimer?.let { handler.removeCallbacks(it) }
        imageTimer = null
        clockUpdate?.let { handler.removeCallbacks(it) }
        clockUpdate = null
    }

    // S贸 troca a tela depois que a pr贸xima m铆dia estiver pronta para aparecer.
    private fun displayOnly(target: View) {
        weatherPanel?.let { if (it !== target) root.removeView(it) }
        if (weatherPanel !== target) weatherPanel = null
        clockPanel?.let { if (it !== target) root.removeView(it) }
        if (clockPanel !== target) clockPanel = null
        emptyPanel?.let { if (it !== target) root.removeView(it) }
        if (emptyPanel !== target) emptyPanel = null

        imageView.visibility = if (target === imageView) View.VISIBLE else View.GONE
        playerView.visibility = if (target === playerView) View.VISIBLE else View.GONE
        webView.visibility = if (target === webView) View.VISIBLE else View.GONE
        target.visibility = View.VISIBLE
        target.bringToFront()
        status.bringToFront()
    }

    private fun playItem(item: JSONObject) {
        val mediaUrl = item.optString("media_url", "")
        val mediaType = item.optString("media_type", "").lowercase()
        val webUrl = item.optString("web_url", mediaUrl)
        val title = item.optString("title", "An煤ncio")
        val duration = item.optInt("duration_seconds", 10).coerceAtLeast(1)
        val needsUrl = mediaType !in listOf("weather", "clock", "time") && !(mediaType == "web" && webUrl.isNotBlank())
        if (mediaUrl.isBlank() && needsUrl) {
            status.text = "M铆dia sem endere莽o: $title"
            status.visibility = View.VISIBLE
            handler.postDelayed({ nextMedia() }, 1500)
            return
        }
        status.visibility = View.GONE
        prepareNextMedia()
        if (mediaType != "video") {
            // Pausa o v铆deo anterior sem limpar seu 煤ltimo quadro da tela.
            exoPlayer?.pause()
        }
        if (mediaType in listOf("image", "video")) {
            // Imagens e v铆deos do Drive seguem a orienta莽茫o definida para a TV.
            applyOrientation(deviceOrientation)
        } else {
            val itemOrientation = item.optString("orientation", "landscape")
            applyOrientation(itemOrientation)
        }
        when (mediaType) {
            "image" -> playImage(mediaUrl, duration)
            "video" -> playVideo(mediaUrl)
            "web" -> playWeb(webUrl, duration)
            "weather" -> playWeather(duration)
            "clock", "time" -> playClock(duration)
            else -> nextMedia()
        }
    }

    // Baixa antecipadamente a pr贸xima imagem da sequ锚ncia normal para que a
    // troca de imagem para imagem aconte莽a sem esperar a rede no fim do an煤ncio.
    private fun prefetchNextImage() {
        if (playlist.length() == 0) return
        val nextIndex = (currentIndex + 1) % playlist.length()
        val nextItem = playlist.optJSONObject(nextIndex) ?: return
        if (nextItem.optString("media_type", "").lowercase() != "image") return
        val url = nextItem.optString("media_url", "")
        if (url.isBlank() || url == preloadedImageUrl) return
        val token = deviceToken ?: return

        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("apikey", supabaseAnonKey)
                if (connection.responseCode !in 200..299) return@execute
                val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bitmap != null) {
                    preloadedImageBitmap?.recycle()
                    preloadedImageBitmap = bitmap
                    preloadedImageUrl = url
                }
            } catch (_: Exception) {
                // Se o pr茅-carregamento falhar, playImage far谩 o download normal.
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun playImage(mediaUrl: String, duration: Int) {
        val token = deviceToken ?: return

        val cachedBitmap = if (preloadedImageUrl == mediaUrl) preloadedImageBitmap else null
        if (cachedBitmap != null) {
            preloadedImageBitmap = null
            preloadedImageUrl = null
            imageView.setImageBitmap(cachedBitmap)
            displayOnly(imageView)
            status.visibility = View.GONE
            val cachedTimer = Runnable { nextMedia() }
            imageTimer = cachedTimer
            handler.postDelayed(cachedTimer, duration * 1000L)
            prefetchNextImage()
            return
        }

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
                    throw Exception("N茫o foi poss铆vel abrir a imagem.")
                }

                runOnUiThread {
                    imageView.setImageBitmap(bitmap)
                    displayOnly(imageView)
                    status.visibility = View.GONE

                    val timer = Runnable {
                        nextMedia()
                    }

                    imageTimer = timer
                    handler.postDelayed(
                        timer, duration * 1000L
                    )
                    prefetchNextImage()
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
        if (parsed == null || (parsed.protocol != "http" && parsed.protocol != "https")) { status.text="Endere莽o de site inv谩lido.";status.visibility=View.VISIBLE;handler.postDelayed({nextMedia()},2000);return }
        status.visibility = View.GONE
        // Mant茅m o an煤ncio anterior na tela at茅 o site come莽ar a ser exibido.
        webView.visibility = View.GONE
        webView.loadUrl(pageUrl)
        val timer=Runnable{nextMedia()};imageTimer=timer;handler.postDelayed(timer,duration*1000L)
    }

    private fun playWeather(duration: Int) {
        imageView.visibility = View.GONE
        playerView.visibility = View.GONE
        webView.visibility = View.GONE
        status.visibility = View.GONE

        val isLandscape = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE

        fun gradient(start: Int, end: Int, radius: Float = 28f): GradientDrawable =
            GradientDrawable(
                if (isLandscape) GradientDrawable.Orientation.TL_BR
                else GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(start, end)
            ).apply { cornerRadius = radius }

        fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                gravity = Gravity.CENTER
                if (bold) setTypeface(null, Typeface.BOLD)
            }

        val white = Color.WHITE
        val muted = Color.rgb(205, 221, 240)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding( if (isLandscape) 54 else 28, if (isLandscape) 30 else 24,
                if (isLandscape) 54 else 28, if (isLandscape) 30 else 24 )
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(8, 24, 48), Color.rgb(17, 65, 105), Color.rgb(23, 111, 145))
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val eyebrow = label("SERT脙O INDOOR  鈥�  CLIMA AO VIVO", 15f, Color.rgb(130, 211, 244), true)
        val city = label("LAGOA GRANDE  |  PERNAMBUCO", if (isLandscape) 23f else 19f, white, true)
        header.addView(eyebrow)
        header.addView(city)

        val content = LinearLayout(this).apply {
            orientation = if (isLandscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, if (isLandscape) 20 else 14, 0, 0)
        }

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = gradient(Color.rgb(31, 91, 139), Color.rgb(22, 67, 112), 32f)
            setPadding(24, 22, 24, 22)
        }
        val weatherIcon = label("鈽€锔�", if (isLandscape) 68f else 58f, white)
        val temperature = label("--掳", if (isLandscape) 104f else 88f, white, true)
        val description = label("Carregando previs茫o...", if (isLandscape) 25f else 21f, white, true)
        val feels = label("Sensa莽茫o t茅rmica: --掳", 17f, muted)
        hero.addView(weatherIcon)
        hero.addView(temperature)
        hero.addView(description)
        hero.addView(feels)

        val stats = LinearLayout(this).apply {
            orientation = if (isLandscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(if (isLandscape) 18 else 0, if (isLandscape) 0 else 16, 0, 0)
        }

        fun statCard(icon: String, title: String, initial: String): Pair<LinearLayout, TextView> {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = gradient(Color.rgb(34, 79, 119), Color.rgb(22, 57, 93), 24f)
                setPadding(18, 18, 18, 18)
            }
            card.addView(label(icon, 30f, white))
            card.addView(label(title.uppercase(Locale("pt", "BR")), 13f, muted, true))
            val value = label(initial, 27f, white, true)
            card.addView(value)
            return Pair(card, value)
        }

        val humidityCard = statCard("馃挧", "Umidade", "--%")
        val windCard = statCard("馃挩", "Vento", "-- km/h")
        if (isLandscape) {
            stats.addView(humidityCard.first, LinearLayout.LayoutParams(0, 0, 1f).apply {
                width = LinearLayout.LayoutParams.MATCH_PARENT
                height = 0
                weight = 1f
                bottomMargin = 14
            })
            stats.addView(windCard.first, LinearLayout.LayoutParams(0, 0, 1f).apply {
                width = LinearLayout.LayoutParams.MATCH_PARENT
                height = 0
                weight = 1f
            })
            content.addView(hero, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.45f))
            content.addView(stats, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f))
        } else {
            stats.addView(humidityCard.first, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            })
            stats.addView(windCard.first, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 8
            })
            content.addView(hero, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            content.addView(stats, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        val updated = label("Atualizando informa莽玫es meteorol贸gicas...", 13f, muted)
        updated.setPadding(0, 16, 0, 0)
        panel.addView(header)
        panel.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        panel.addView(updated)
        root.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        weatherPanel = panel
        displayOnly(panel)

        executor.execute {
            try {
                val address = URL("https://api.open-meteo.com/v1/forecast?latitude=-8.99&longitude=-40.27&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&timezone=America%2FRecife")
                val connection = address.openConnection() as HttpURLConnection
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val current = JSONObject(response).getJSONObject("current")
                val temp = current.optDouble("temperature_2m", 0.0).toInt()
                val feelsLike = current.optDouble("apparent_temperature", 0.0).toInt()
                val humidity = current.optInt("relative_humidity_2m", 0)
                val wind = current.optDouble("wind_speed_10m", 0.0).toInt()
                val code = current.optInt("weather_code", 0)
                val (condition, icon) = when (code) {
                    0 -> "C茅u limpo" to "鈽€锔�"
                    1 -> "Predominantemente limpo" to "馃尋锔�"
                    2 -> "Parcialmente nublado" to "鉀�"
                    3 -> "Nublado" to "鈽侊笍"
                    45, 48 -> "Neblina" to "馃尗锔�"
                    51, 53, 55 -> "Garoa" to "馃對锔�"
                    61, 63, 65 -> "Chuva" to "馃導锔�"
                    80, 81, 82 -> "Pancadas de chuva" to "馃導锔�"
                    95, 96, 99 -> "Trovoadas" to "鉀堬笍"
                    else -> "Condi莽茫o do tempo" to "馃尋锔�"
                }
                runOnUiThread {
                    temperature.text = "$temp掳"
                    weatherIcon.text = icon
                    description.text = condition
                    feels.text = "Sensa莽茫o t茅rmica: $feelsLike掳"
                    humidityCard.second.text = "$humidity%"
                    windCard.second.text = "$wind km/h"
                    updated.text = "DADOS ATUALIZADOS  鈥�  ${SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())}"
                }
            } catch (_: Exception) {
                runOnUiThread {
                    description.text = "Previs茫o indispon铆vel"
                    updated.text = "Confira a conex茫o com a internet"
                }
            }
        }

        val timer = Runnable { nextMedia() }
        imageTimer = timer
        handler.postDelayed(timer, duration * 1000L)
    }

    private fun playClock(duration: Int) {
        imageView.visibility = View.GONE
        playerView.visibility = View.GONE
        webView.visibility = View.GONE
        status.visibility = View.GONE
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 24, 28, 24)
            setBackgroundColor(Color.rgb(12, 22, 35))
        }
        val label = TextView(this).apply {
            text = "HOR脕RIO DE BRAS脥LIA"
            textSize = 22f
            letterSpacing = 0.18f
            setTextColor(Color.rgb(242, 145, 48))
            gravity = Gravity.CENTER
        }
        val time = TextView(this).apply {
            text = "--:--:--"
            textSize = 92f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val date = TextView(this).apply {
            textSize = 28f
            setTextColor(Color.rgb(225, 230, 238))
            gravity = Gravity.CENTER
        }
        panel.addView(label)
        panel.addView(time)
        panel.addView(date)
        root.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        clockPanel = panel
        displayOnly(panel)
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale("pt", "BR")).apply {
            timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
        }
        val dateFormat = SimpleDateFormat("EEEE, dd 'de' MMMM 'de' yyyy", Locale("pt", "BR")).apply {
            timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
        }
        val updater = object : Runnable {
            override fun run() {
                val now = Date()
                time.text = timeFormat.format(now)
                date.text = dateFormat.format(now).replaceFirstChar { it.uppercase(Locale("pt", "BR")) }
                handler.postDelayed(this, 1000L)
            }
        }
        clockUpdate = updater
        updater.run()
        val timer = Runnable { nextMedia() }
        imageTimer = timer
        handler.postDelayed(timer, duration * 1000L)
    }

    private fun createVideoPlayer(): ExoPlayer {
        val token = deviceToken ?: throw IllegalStateException("TV sem token")
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "apikey" to supabaseAnonKey
        )
        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(60000)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (player === exoPlayer) {
                    displayOnly(playerView)
                    status.visibility = View.GONE
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && player === exoPlayer) {
                    nextMedia()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (player === exoPlayer) {
                    status.text = "Erro no v铆deo: ${error.message ?: "falha de reprodu莽茫o"}"
                    status.visibility = View.VISIBLE
                    handler.postDelayed({ nextMedia() }, 1500)
                } else if (player === preloadedVideoPlayer) {
                    preloadedVideoPlayer?.release()
                    preloadedVideoPlayer = null
                    preloadedVideoUrl = null
                }
            }
        })
        return player
    }

    // Prepara o pr贸ximo v铆deo em um segundo ExoPlayer enquanto o atual ainda toca.
    // Assim a conex茫o e o buffer inicial s茫o feitos antes da troca de an煤ncio.
    private fun preloadNextVideo() {
        if (playingRandom || playlist.length() < 2) return
        val nextIndex = (currentIndex + 1) % playlist.length()
        val next = playlist.optJSONObject(nextIndex) ?: return
        if (next.optString("media_type", "").lowercase() != "video") return
        val url = next.optString("media_url", "")
        if (url.isBlank() || url == preloadedVideoUrl) return
        try {
            preloadedVideoPlayer?.release()
            preloadedVideoPlayer = createVideoPlayer().also { p ->
                preloadedVideoUrl = url
                p.setMediaItem(MediaItem.fromUri(url))
                p.prepare()
                p.playWhenReady = false
            }
        } catch (_: Exception) {
            preloadedVideoPlayer?.release()
            preloadedVideoPlayer = null
            preloadedVideoUrl = null
        }
    }

    private fun switchToPreloadedVideo(url: String, next: ExoPlayer) {
        if (preloadedVideoPlayer !== next || preloadedVideoUrl != url) return
        val old = exoPlayer
        exoPlayer = next
        preloadedVideoPlayer = null
        preloadedVideoUrl = null
        pendingVideoUrl = null
        playerView.player = next
        next.playWhenReady = true
        old?.release()
    }

    private fun playVideo(mediaUrl: String) {
        try {
            status.visibility = View.GONE
            val readyNext = if (preloadedVideoUrl == mediaUrl) preloadedVideoPlayer else null
            if (readyNext != null) {
                if (readyNext.playbackState == Player.STATE_READY) {
                    switchToPreloadedVideo(mediaUrl, readyNext)
                } else {
                    // Mant茅m o 煤ltimo quadro do v铆deo anterior at茅 o pr贸ximo estar pronto.
                    pendingVideoUrl = mediaUrl
                    readyNext.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY && pendingVideoUrl == mediaUrl) {
                                switchToPreloadedVideo(mediaUrl, readyNext)
                            }
                        }
                    })
                }
            } else {
                preloadedVideoPlayer?.release()
                preloadedVideoPlayer = null
                preloadedVideoUrl = null
                pendingVideoUrl = null
                val player = exoPlayer ?: createVideoPlayer().also { exoPlayer = it; playerView.player = it }
                playerView.player = player
                player.setMediaItem(MediaItem.fromUri(mediaUrl))
                player.prepare()
                player.playWhenReady = true
            }
            preloadNextVideo()
            prefetchNextImage()
        } catch (e: Exception) {
            status.text = "Erro no v铆deo: ${e.message}"
            status.visibility = View.VISIBLE
            handler.postDelayed({ nextMedia() }, 1500)
        }
    }

    private fun nextMedia() {
        imageTimer?.let { handler.removeCallbacks(it) }
        imageTimer = null
        if (playingRandom) {
            playingRandom = false
            playCurrent()
            return
        }
        if (playlist.length() == 0) {
            showEmptyPlaylist()
            return
        }
        adsSinceRandom++
        currentIndex++
        if (currentIndex >= playlist.length()) currentIndex = 0
        if (tryPlayRandom()) return
        playCurrent()
    }

    private fun playRandomOnly() {
        val candidates = (0 until randomPlaylist.length()).mapNotNull { randomPlaylist.optJSONObject(it) }
        if (candidates.isEmpty()) { showEmptyPlaylist(); return }
        var choices = candidates.filter { it.optString("schedule_id") != lastRandomScheduleId }
        if (choices.isEmpty()) choices = candidates
        val chosen = choices.random()
        playingRandom = true
        lastRandomScheduleId = chosen.optString("schedule_id")
        lastRandomAt = System.currentTimeMillis()
        playItem(chosen)
    }

    private fun tryPlayRandom(): Boolean {
        if (randomPlaylist.length() == 0) return false
        val now = System.currentTimeMillis()
        val eligible = mutableListOf<JSONObject>()
        for (i in 0 until randomPlaylist.length()) {
            val item = randomPlaylist.optJSONObject(i) ?: continue
            val mode = item.optString("random_mode", "none")
            val due = when (mode) {
                "interval" -> {
                    val minutes = item.optInt("random_interval_minutes", 10).coerceAtLeast(1)
                    now - lastRandomAt >= minutes * 60_000L
                }
                "count" -> adsSinceRandom >= item.optInt("random_after_items", 5).coerceAtLeast(1)
                else -> false
            }
            if (due) eligible.add(item)
        }
        if (eligible.isEmpty()) return false
        var choices = eligible.filter { it.optString("schedule_id") != lastRandomScheduleId }
        if (choices.isEmpty()) choices = eligible
        val chosen = choices.random()
        playingRandom = true
        lastRandomScheduleId = chosen.optString("schedule_id")
        lastRandomAt = now
        adsSinceRandom = 0
        playItem(chosen)
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        exoPlayer?.release()
        exoPlayer = null
        preloadedImageBitmap?.recycle()
        preloadedImageBitmap = null
        preloadedImageUrl = null
        preloadedVideoPlayer?.release()
        preloadedVideoPlayer = null
        preloadedVideoUrl = null
        pendingVideoUrl = null
        webView.destroy()

        executor.shutdownNow()
        super.onDestroy()
    }
}
