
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
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(12, 22, 35))
            setPadding(24, 24, 24, 24)
        }
        val mark = TextView(this).apply {
            text = "✦"
            textSize = 76f
            setTextColor(Color.rgb(242, 145, 48))
            gravity = Gravity.CENTER
        }
        val brand = TextView(this).apply {
            text = "SERTÃO INDOOR"
            textSize = 42f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "SINALIZAÇÃO DIGITAL"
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

        // Reaproveita o player para reduzir o intervalo entre vídeos.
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

    // Cancela apenas os temporizadores da mídia anterior. A imagem/vídeo atual
    // continua visível enquanto o próximo anúncio é carregado.
    private fun prepareNextMedia() {
        imageTimer?.let { handler.removeCallbacks(it) }
        imageTimer = null
        clockUpdate?.let { handler.removeCallbacks(it) }
        clockUpdate = null
    }

    // Só troca a tela depois que a próxima mídia estiver pronta para aparecer.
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
        val title = item.optString("title", "Anúncio")
        val duration = item.optInt("duration_seconds", 10).coerceAtLeast(1)
        val needsUrl = mediaType !in listOf("weather", "clock", "time") && !(mediaType == "web" && webUrl.isNotBlank())
        if (mediaUrl.isBlank() && needsUrl) {
            status.text = "Mídia sem endereço: $title"
            status.visibility = View.VISIBLE
            handler.postDelayed({ nextMedia() }, 1500)
            return
        }
        status.visibility = View.GONE
        prepareNextMedia()
        when (mediaType) {
            "image" -> playImage(mediaUrl, duration)
            "video" -> playVideo(mediaUrl)
            "web" -> playWeb(webUrl, duration)
            "weather" -> playWeather(duration)
            "clock", "time" -> playClock(duration)
            else -> nextMedia()
        }
    }

    // Baixa antecipadamente a próxima imagem da sequência normal para que a
    // troca de imagem para imagem aconteça sem esperar a rede no fim do anúncio.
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
                // Se o pré-carregamento falhar, playImage fará o download normal.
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
                    throw Exception("Não foi possível abrir a imagem.")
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
        if (parsed == null || (parsed.protocol != "http" && parsed.protocol != "https")) { status.text="Endereço de site inválido.";status.visibility=View.VISIBLE;handler.postDelayed({nextMedia()},2000);return }
        status.visibility = View.GONE
        // Mantém o anúncio anterior na tela até o site começar a ser exibido.
        webView.visibility = View.GONE
        webView.loadUrl(pageUrl)
        val timer=Runnable{nextMedia()};imageTimer=timer;handler.postDelayed(timer,duration*1000L)
    }

    private fun playWeather(duration: Int) {
        imageView.visibility = View.GONE
        playerView.visibility = View.GONE
        webView.visibility = View.GONE
        status.visibility = View.GONE

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 24)
            setBackgroundColor(Color.rgb(16, 40, 70))
        }
        val city = TextView(this).apply {
            text = "LAGOA GRANDE • PERNAMBUCO"
            textSize = 25f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val temperature = TextView(this).apply {
            text = "--°"
            textSize = 76f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val description = TextView(this).apply {
            text = "Carregando previsão do tempo..."
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val details = TextView(this).apply {
            text = "Sensação: --°     Umidade: --%     Vento: -- km/h"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 0)
        }
        panel.addView(city)
        panel.addView(temperature)
        panel.addView(description)
        panel.addView(details)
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
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val current = JSONObject(response).getJSONObject("current")
                val temp = current.optDouble("temperature_2m", 0.0).toInt()
                val feels = current.optDouble("apparent_temperature", 0.0).toInt()
                val humidity = current.optInt("relative_humidity_2m", 0)
                val wind = current.optDouble("wind_speed_10m", 0.0).toInt()
                val code = current.optInt("weather_code", 0)
                val condition = when (code) {
                    0 -> "Céu limpo"
                    1 -> "Predominantemente limpo"
                    2 -> "Parcialmente nublado"
                    3 -> "Nublado"
                    45, 48 -> "Neblina"
                    51, 53, 55 -> "Garoa"
                    61, 63, 65 -> "Chuva"
                    80, 81, 82 -> "Pancadas de chuva"
                    95, 96, 99 -> "Trovoadas"
                    else -> "Condição do tempo"
                }
                runOnUiThread {
                    temperature.text = "$temp°"
                    description.text = condition
                    details.text = "Sensação: $feels°     Umidade: $humidity%     Vento: $wind km/h"
                }
            } catch (_: Exception) {
                runOnUiThread {
                    description.text = "Não foi possível atualizar o clima"
                    details.text = "Verifique a conexão da TV"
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
            text = "HORÁRIO DE BRASÍLIA"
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

    private fun playVideo(mediaUrl: String) {
        val token = deviceToken ?: return

        try {
            // O PlayerView mantém o último frame entre vídeos; se a mídia atual
            // for uma imagem/site, ela permanece na frente até o primeiro frame novo.
            playerView.visibility = View.VISIBLE
            if (imageView.visibility == View.VISIBLE) imageView.bringToFront()
            status.visibility = View.GONE

            val player = exoPlayer ?: run {
                val headers = mapOf(
                    "Authorization" to "Bearer $token",
                    "apikey" to supabaseAnonKey
                )

                val httpFactory = DefaultHttpDataSource.Factory()
                    .setDefaultRequestProperties(headers)
                    .setConnectTimeoutMs(20000)
                    .setReadTimeoutMs(60000)

                val mediaSourceFactory =
                    DefaultMediaSourceFactory(httpFactory)

                ExoPlayer.Builder(this)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build()
                    .also { newPlayer ->

                        exoPlayer = newPlayer
                        playerView.player = newPlayer

                        newPlayer.addListener(object : Player.Listener {

                            override fun onRenderedFirstFrame() {
                                displayOnly(playerView)
                                status.visibility = View.GONE
                            }

                            override fun onPlaybackStateChanged(
                                playbackState: Int
                            ) {
                                if (playbackState == Player.STATE_ENDED) {
                                    nextMedia()
                                }
                            }

                            override fun onPlayerError(
                                error: PlaybackException
                            ) {
                                status.text =
                                    "Erro no vídeo: ${error.message ?: "falha de reprodução"}"

                                status.visibility = View.VISIBLE

                                handler.postDelayed({
                                    nextMedia()
                                }, 3000)
                            }
                        })
                    }
            }

            if (imageView.visibility != View.VISIBLE && webView.visibility != View.VISIBLE &&
                weatherPanel == null && clockPanel == null) {
                playerView.bringToFront()
            }
            player.setMediaItem(MediaItem.fromUri(mediaUrl))
            player.prepare()
            player.playWhenReady = true
            // Enquanto o vídeo atual toca, deixa a próxima imagem pronta.
            prefetchNextImage()

        } catch (e: Exception) {
            status.text = "Erro no vídeo: ${e.message}"
            status.visibility = View.VISIBLE

            handler.postDelayed({
                nextMedia()
            }, 3000)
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
        webView.destroy()

        executor.shutdownNow()
        super.onDestroy()
    }
}

