package dev.lumacast.tv

import android.app.Activity
import android.graphics.Color
import android.media.AudioManager
import android.net.*
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.*
import android.view.*
import android.widget.FrameLayout
import java.net.Inet4Address
import java.nio.ByteBuffer
import java.util.concurrent.Executors

private data class Lan(val net: Network, val ip: Int, val prefix: Int, val gateway: Int)

private fun ConnectivityManager.lan(): Lan? {
    val net = activeNetwork ?: return null
    val caps = getNetworkCapabilities(net) ?: return null
    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
        !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
          caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null
    val links = getLinkProperties(net) ?: return null
    val local = links.linkAddresses.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress }
        ?: return null
    val gateway = links.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
    return Lan(net,ByteBuffer.wrap(local.address.address).int,local.prefixLength,
        gateway?.let { ByteBuffer.wrap(it.address).int } ?: 0)
}

class MainActivity : Activity(), SurfaceHolder.Callback {
    private val ui = Handler(Looper.getMainLooper())
    private val network by lazy { getSystemService(ConnectivityManager::class.java)!! }
    private val nsd by lazy { getSystemService(NsdManager::class.java)!! }
    private val registrations = mutableListOf<NsdManager.RegistrationListener>()
    private lateinit var screen: Welcome
    private lateinit var displayView: SurfaceView
    private var resumed = false
    private var surfaceReady = false
    private var session: Session? = null
    private var manual = false
    private var fitted: Size? = null
    private var timeout: Runnable? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java)!! }
    private val focus by lazy {
        android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener({ change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS && session != null) end(State.PAUSED)
            },ui).build()
    }

    private companion object {
        // One native server per process, including during activity recreation.
        val control = Executors.newSingleThreadExecutor()
    }

    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) = refresh()
        override fun onLost(n: Network) {
            if (session?.lan?.net == n) end(State.OFFLINE)
            refresh()
        }
        override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) = refresh()
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        displayView = SurfaceView(this)
        displayView.setSecure(true)
        displayView.holder.addCallback(this)
        screen = Welcome(this)
        root.addView(displayView,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        root.addView(screen,FrameLayout.LayoutParams(-1,-1))
        root.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fitted?.let { fit(it) } }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        network.registerDefaultNetworkCallback(watch,ui)
        refresh()
    }

    override fun onPause() {
        resumed = false
        runCatching { network.unregisterNetworkCallback(watch) }
        end(State.PAUSED)
        super.onPause()
    }

    override fun surfaceCreated(holder: SurfaceHolder) { surfaceReady = true; refresh() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { surfaceReady = false; end(State.PAUSED, syncVideo = true) }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_BACK && session != null && screen.state in
            listOf(State.WATCHING,State.PIN,State.LINKED)) {
            if (event.repeatCount == 0) end(State.PAUSED)
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
            code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (event.repeatCount == 0) {
                if (session != null) end(State.PAUSED)
                else { manual = false; refresh() }
            }
            return true
        }
        return super.onKeyDown(code,event)
    }

    private fun fit(size: Size) {
        fitted = size
        val parent = displayView.parent as View
        if (parent.width <= 0 || parent.height <= 0) return
        val scale = minOf(parent.width.toDouble()/size.w,parent.height.toDouble()/size.h)
        val w = (size.w * scale).toInt().coerceAtLeast(1)
        val h = (size.h * scale).toInt().coerceAtLeast(1)
        val lp = displayView.layoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            displayView.layoutParams = lp
        }
    }

    private fun refresh() {
        if (!resumed || !surfaceReady || manual) return
        val lan = network.lan()
        if (lan == session?.lan && session != null) return
        end(if (lan == null) State.OFFLINE else State.START)
        if (lan == null) return
        screen.update(State.START)
        session = Session(lan).also { s -> control.execute { s.start() } }
        deadline(18000)
    }

    private fun deadline(ms: Long = 0) {
        timeout?.let { ui.removeCallbacks(it) }
        timeout = if (ms > 0) Runnable { end(State.PAUSED) }.also { ui.postDelayed(it,ms) } else null
    }

    // Only technical decoder state for local adb diagnostics. No PIN, peer or media.
    private var lastStatus = "idle"
    override fun dump(prefix: String, fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        writer.println(prefix + "VelaVideo " + (session?.player?.stats() ?: lastStatus))
    }

    private fun end(state: State, syncVideo: Boolean = false) {
        deadline()
        manual = state == State.PAUSED || state == State.FAILED || state == State.DECODER
        val previous = session
        if (previous != null) lastStatus = state.name + " " + previous.player.stats()
        session = null
        fitted = null
        screen.update(state)
        if (previous != null) {
            previous.player.cancel()
            if (syncVideo) previous.player.awaitVideoRelease(1000)
            registrations.forEach { runCatching { nsd.unregisterService(it) } }
            registrations.clear()
            audioManager.abandonAudioFocusRequest(focus)
            control.execute {
                previous.engine?.stop()
                previous.player.awaitRelease()
            }
        }
    }

    private inner class Session(val lan: Lan) {
        var engine: Engine? = null
        private var published = 0
        private var name = RECEIVER_NAME
        private fun current(block: () -> Unit) { ui.post { if (session === this) block() } }

        val player = Playback(displayView.holder.surface, { size -> current {
            deadline()
            fit(size)
            screen.update(State.WATCHING)
        } }, { video -> current {
            if (video) end(State.DECODER)
            else android.widget.Toast.makeText(this@MainActivity,screen.audioError,android.widget.Toast.LENGTH_LONG).show()
        } })

        private fun receive(kind: Int, arg: Long, data: ByteArray?) {
            when (kind) {
                -2 -> current {
                    screen.update(State.PIN,arg.toString().padStart(4,'0'))
                    deadline(60000)
                }
                -3 -> current {
                    audioManager.requestAudioFocus(focus)
                    screen.update(State.LINKED)
                    deadline(25000)
                }
                -4 -> current { end(State.PAUSED) }
                -6 -> current { end(State.DECODER) }
                else -> player.accept(kind,arg,data)
            }
        }

        fun start() {
            try {
                val receiver = Engine(::receive)
                engine = receiver
                val fps = if (supports("video/avc",60)) 60 else 30
                val port = receiver.open(lan.ip,lan.prefix,lan.gateway,supports("video/hevc",fps),fps)
                check(port > 0)
                val video = receiver.attributes(true)
                val audio = receiver.attributes(false).toMutableMap()
                val alac = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                    .codecInfos.any { !it.isEncoder && it.supportedTypes.contains("audio/alac") }
                if (!alac) audio["cn"] = "0,2,3"
                val id = video.getValue("deviceid").replace(":","")
                current {
                    if (network.lan() != lan) { end(State.OFFLINE); return@current }
                    try {
                        publish("_airplay._tcp",name,video,port)
                        publish("_raop._tcp",id + "@" + RECEIVER_NAME,audio,port)
                    } catch (_: Exception) { end(State.FAILED) }
                }
            } catch (_: Exception) { current { end(State.FAILED) } }
            catch (_: LinkageError) { current { end(State.FAILED) } }
        }

        private fun publish(type: String, alias: String, fields: Map<String,String>, serverPort: Int) {
            val info = NsdServiceInfo().apply {
                serviceName = alias
                serviceType = type
                port = serverPort
                fields.forEach { (k,v) -> setAttribute(k,v) }
                if (Build.VERSION.SDK_INT >= 33) network = lan.net
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(result: NsdServiceInfo) {
                    ui.post {
                        if (session !== this@Session) {
                            runCatching { nsd.unregisterService(this) }
                        } else {
                            if (type == "_airplay._tcp") name = result.serviceName
                            if (++published == 2 && screen.state == State.START) {
                                screen.update(State.READY,name)
                                deadline(600000)
                            }
                        }
                    }
                }
                override fun onRegistrationFailed(s: NsdServiceInfo, code: Int) = current { end(State.FAILED) }
                override fun onServiceUnregistered(s: NsdServiceInfo) {}
                override fun onUnregistrationFailed(s: NsdServiceInfo, code: Int) {}
            }
            nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener)
            registrations.add(listener)
        }
    }
}
