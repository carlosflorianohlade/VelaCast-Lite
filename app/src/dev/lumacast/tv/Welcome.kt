package dev.lumacast.tv

import android.content.Context
import android.graphics.*
import android.view.View
import java.util.Locale

internal enum class State { START, READY, OFFLINE, PIN, LINKED, WATCHING, PAUSED, FAILED, DECODER }

internal class Welcome(context: Context) : View(context) {
    var state = State.START
        private set
    private var detail = ""
    private val italian = Locale.getDefault().language == "it"
    private fun tr(it: String, en: String) = if (italian) it else en
    val audioError = tr("Formato audio non supportato dalla TV","Audio format unavailable on this TV")
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plain = Typeface.create("sans-serif",Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val white = Color.rgb(246,249,255)
    private val text = Color.rgb(188,201,222)
    private val ice = Color.rgb(149,212,255)
    private val ink = Color.rgb(8,15,30)
    private val backgroundGlow = RadialGradient(980f,342f,590f,0xff213663.toInt(),ink,Shader.TileMode.CLAMP)
    private val clipShape = Path().apply { addRoundRect(0f,0f,204f,204f,14f,14f,Path.Direction.CW) }
    private val gradMain = LinearGradient(45f,35f,162f,211f,
        intArrayOf(0xffaecfff.toInt(),0xff358efc.toInt(),0xff3541c5.toInt(),0xff181745.toInt()),null,Shader.TileMode.CLAMP)
    private val gradTeal = LinearGradient(5f,195f,113f,70f,0xff03245b.toInt(),0xff49ded4.toInt(),Shader.TileMode.CLAMP)
    private val gradViolet = LinearGradient(100f,100f,146f,214f,0xffaea8ff.toInt(),0xff4524a7.toInt(),Shader.TileMode.CLAMP)

    fun update(next: State, value: String = "") {
        detail = value
        state = next
        visibility = if (next == State.WATCHING) GONE else VISIBLE
        contentDescription = if (next == State.PIN) tr("Codice sulla TV","Code on TV") else RECEIVER_NAME
        invalidate()
    }

    private fun Canvas.label(value: String, x: Float, y: Float, size: Float, color: Int = white,
                             bold: Boolean = false, centered: Boolean = false) {
        brush.apply {
            shader = null
            style = Paint.Style.FILL
            typeface = if (bold) medium else plain
            textSize = size
            this.color = color
            textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        }
        drawText(value,x,y,brush)
    }

    private fun Canvas.panel(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, line: Float = 0f) {
        brush.shader = null
        brush.style = if (line > 0) Paint.Style.STROKE else Paint.Style.FILL
        brush.color = color
        brush.strokeWidth = line
        drawRoundRect(x,y,x+w,y+h,r,r,brush)
    }

    private fun Canvas.devices() {
        panel(751f,205f,417f,257f,24f,Color.rgb(11,20,40))
        panel(751f,205f,417f,257f,24f,0x88ccdeff.toInt(),3f)
        panel(901f,479f,120f,5f,3f,0x88ccdeff.toInt())
        for (step in 0..1) {
            val phone = step == 1
            if (phone) {
                panel(720f,313f,110f,218f,21f,ink)
                panel(720f,313f,110f,218f,21f,0xffd5e5fb.toInt(),3f)
            }
            save()
            if (phone) {
                translate(727f,320f)
                scale(96f/204f,1f)
            } else {
                translate(762f,216f)
                scale(395f/204f,235f/204f)
            }
            clipPath(clipShape)
            drawColor(Color.rgb(31,43,91))
            brush.style = Paint.Style.FILL
            brush.shader = gradMain
            drawCircle(137f,163f,143f,brush)
            brush.shader = gradTeal
            drawCircle(-4f,202f,120f,brush)
            brush.shader = gradViolet
            drawCircle(191f,214f,112f,brush)
            restore()
        }
        panel(758f,326f,34f,6f,3f,ink)
        panel(755f,517f,40f,3f,2f,white)
    }

    override fun onDraw(canvas: Canvas) = with(canvas) {
        drawColor(ink)
        val factor = minOf(width/1280f,height/720f)
        translate((width-1280*factor)/2,(height-720*factor)/2)
        scale(factor,factor)
        brush.style = Paint.Style.FILL
        brush.shader = backgroundGlow
        drawRect(0f,0f,1280f,720f,brush)
        panel(96f,71f,33f,23f,5f,ice,2.7f)
        panel(104f,79f,33f,23f,5f,ink)
        panel(104f,79f,33f,23f,5f,white,2.7f)
        label(RECEIVER_NAME,153f,98f,29f,white,true)
        val ready = state == State.READY
        val waiting = state == State.START || state == State.LINKED
        val pairing = state == State.PIN
        val live = ready || pairing || waiting
        val badge = if (ready) tr("In ascolto","Ready") else if (live) tr("Connessione","Connecting")
            else tr("Ricezione sospesa","Receiver off")
        val accent = if (ready) 0xff63e6b2.toInt() else if (live) ice else text
        label(badge,1084f,95f,19f,text,false,true)
        panel(1070f-brush.measureText(badge)/2,82f,10f,10f,5f,accent)
        val title = when (state) {
            State.READY -> tr("Duplica schermo","Screen Mirroring")
            State.PIN -> tr("Inserisci il codice","Enter the code")
            State.LINKED -> tr("Dispositivo associato","Device paired")
            State.START -> tr("Preparazione…","Getting ready…")
            State.OFFLINE -> tr("Rete non disponibile","Network unavailable")
            State.FAILED -> tr("Avvio non riuscito","Couldn’t start")
            State.DECODER -> tr("Video interrotto","Video stopped")
            else -> tr("Ricezione sospesa","Receiver off")
        }
        label(title,94f,285f,54f,white,true)
        val lines = when (state) {
            State.READY -> listOf(tr("Apri il Centro di Controllo sul dispositivo Apple.","Open Control Center on your Apple device."),
                tr("Tocca Duplica schermo e scegli","Select Screen Mirroring and choose"),detail)
            State.PIN -> listOf(tr("Digita sul dispositivo Apple il codice","On your Apple device, enter the code"),
                tr("che vedi qui a destra.","shown on the right."),tr("Valido per 60 secondi","Valid for 60 seconds"))
            State.OFFLINE -> listOf(tr("Collega TV e telefono alla stessa rete privata.","Connect both devices to the same private network."),
                tr("Verifica il Wi-Fi o il cavo Ethernet.","Check Wi-Fi or Ethernet."))
            State.FAILED -> listOf(tr("Controlla la rete locale e riprova.","Check your local network and try again."))
            State.DECODER -> listOf(tr("Riavvia la duplicazione dal telefono.","Restart mirroring from your phone."))
            State.PAUSED -> listOf(tr("Premi OK per una nuova connessione.","Press OK to start a new connection."))
            else -> listOf(tr("Attendi qualche istante.","Please wait a moment."))
        }
        lines.forEachIndexed { i,s ->
            label(s,97f,350f+i*40f,if (i==2) 28f else 23f,if (i==2) ice else text,i==2)
        }
        if (pairing) {
            panel(756f,231f,412f,210f,32f,0x402e4171)
            panel(756f,231f,412f,210f,32f,0x606b92dc,2f)
            label(detail.toList().joinToString(" "),962f,368f,92f,white,true,true)
        } else devices()
        val action = when {
            pairing -> tr("Annulla","Cancel")
            live -> tr("Sospendi","Pause")
            state == State.PAUSED -> tr("Avvia","Start")
            else -> tr("Riprova","Retry")
        }
        panel(96f,559f,205f,62f,31f,white)
        panel(113f,574f,46f,32f,12f,ink)
        label("OK",136f,596f,16f,white,true,true)
        label(action,220f,597f,21f,ink,true,true)
        label(tr("Solo rete locale   ·   PIN temporaneo","Local network   ·   Temporary PIN"),1020f,599f,19f,text,false,true)
    }
}
