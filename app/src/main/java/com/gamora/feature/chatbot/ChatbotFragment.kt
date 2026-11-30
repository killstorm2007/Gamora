
package com.gamora.feature.chatbot

import android.view.ViewGroup
import android.graphics.drawable.GradientDrawable
import android.animation.ValueAnimator
import android.animation.ObjectAnimator
import com.gamora.core.ui.IconoDialogo
import com.gamora.core.ui.dialogo
import com.gamora.core.ui.Moneda
import com.gamora.core.ui.localeApp
import com.gamora.core.texto
import com.gamora.core.nombre
import com.gamora.core.ui.dp
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.gamora.R
import com.gamora.core.auth.AuthRepository
import com.gamora.feature.goals.GamoraGoalStore
import com.gamora.feature.transactions.GamoraTransactionStore
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.launch


private val SUGERENCIAS = listOf(
    texto(R.string.chatbot_analiza_mis_gastos_de),
    texto(R.string.chatbot_en_que_puedo_recortar),
    texto(R.string.chatbot_como_voy_con_mis),
    texto(R.string.chatbot_hazme_un_plan_de)
)

class ChatbotFragment : Fragment(R.layout.fragment_chatbot) {

    // Lo que se envía a Gemini como memoria de la conversación.
    private val historial = mutableListOf<MensajeChat>()

    private var iaAutorizada = false
    private var presupuestoCentavos = 0L
    private var esperando = false

    private lateinit var contenedor: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var botonEnviar: View
    private lateinit var sugerencias: ChipGroup

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        contenedor = view.findViewById(R.id.layoutChatMessages)
        scroll = view.findViewById(R.id.scrollChat)
        input = view.findViewById(R.id.txtChatMessage)
        botonEnviar = view.findViewById(R.id.btnSendMessage)
        sugerencias = view.findViewById(R.id.groupSugerencias)

        view.findViewById<View>(R.id.btnBackChat).setOnClickListener {
            findNavController().navigateUp()
        }

        view.findViewById<View>(R.id.btnBorrarChat).setOnClickListener {
            confirmarBorrado()
        }

        botonEnviar.setOnClickListener { enviar(input.text.toString()) }

        input.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEND) {
                enviar(input.text.toString())
                true
            } else false
        }

        SUGERENCIAS.forEach { texto ->
            sugerencias.addView(
                Chip(requireContext()).apply {
                    text = texto
                    setOnClickListener { enviar(texto) }
                }
            )
        }

        // Al abrir el teclado el área de mensajes se achica: seguir mostrando lo último.
        scroll.addOnLayoutChangeListener { _, _, _, _, abajo, _, _, _, abajoAntes ->
            if (abajo < abajoAntes) bajar(animado = false)
        }

        habilitar(false)
        cargarConversacion()
    }

    private fun cargarConversacion() {
        AuthRepository.obtenerConsentimiento(
            onSuccess = { consentimiento ->
                iaAutorizada = consentimiento.iaAutorizada

                ChatRepository.cargar(
                    onSuccess = { mensajes ->
                        if (!isAdded || view == null) return@cargar

                        historial.clear()
                        historial += mensajes
                        mensajes.forEach { agregarBurbuja(it.texto, it.esUsuario) }

                        if (!iaAutorizada && mensajes.isEmpty()) {
                            agregarBurbuja(
                                texto(R.string.chatbot_puedo_darte_consejos_generales),
                                false
                            )
                        }

                        sugerencias.visibility = if (mensajes.isEmpty()) View.VISIBLE else View.GONE
                        habilitar(true)
                        bajar(false)
                        seguirRespuesta()
                    },
                    onError = ::mostrarErrorInicial
                )
            },
            onError = ::mostrarErrorInicial
        )

        AuthRepository.obtenerPreferenciasFinancieras(
            onSuccess = { presupuestoCentavos = it.presupuestoMensualCentavos },
            onError = {}
        )
    }

    private fun mostrarErrorInicial(mensaje: String) {
        if (!isAdded || view == null) return
        agregarBurbuja(texto(R.string.chatbot_no_pude_cargar_la, mensaje), false)
        habilitar(true)
        seguirRespuesta()
    }

    private fun enviar(texto: String) {
        val mensaje = texto.trim()
        if (mensaje.isBlank() || esperando || RespuestaEnCurso.enCurso) return

        input.text.clear()
        sugerencias.visibility = View.GONE

        val pregunta = MensajeChat(esUsuario = true, texto = mensaje)
        agregarBurbuja(mensaje, true)
        ChatRepository.guardar(pregunta)

        bajar()

        // Copia del historial previo: la pregunta va aparte, después de él.
        val memoria = historial.toList()
        historial += pregunta

        val conversacion = aContenido(memoria) + content(role = "user") { text(mensaje) }
        RespuestaEnCurso.iniciar(conversacion.toList(), instrucciones())
    }

    /**
     * Muestra la respuesta en curso. Sigue aunque la persona salga de la pantalla: al volver se
     * engancha a la que se está escribiendo o muestra la que terminó mientras no estaba.
     */
    private fun seguirRespuesta() {
        var burbuja: TextView? = null

        viewLifecycleOwner.lifecycleScope.launch {
            RespuestaEnCurso.estado.collect { estado ->
                if (estado == null) return@collect

                // Antes de que llegue texto: burbuja "Escribiendo" con puntos animados.
                if (!estado.terminada && estado.esperando) {
                    mostrarIndicador(estado.texto)
                    habilitar(false)
                    bajar(animado = false)
                    return@collect
                }
                quitarIndicador()

                if (!estado.terminada) {
                    val actual = burbuja ?: agregarBurbuja(estado.texto, false).also { burbuja = it }
                    actual.text = estado.texto
                    habilitar(false)
                    bajar(animado = false)
                    return@collect
                }

                val respuesta = estado.respuesta
                when {
                    burbuja != null -> burbuja?.text = estado.texto
                    // Terminó fuera de la pantalla y el historial cargado aún no la tenía.
                    respuesta != null && historial.none { it.fecha == respuesta.fecha && !it.esUsuario } ->
                        agregarBurbuja(respuesta.texto, false)
                }
                if (respuesta != null && historial.none { it.fecha == respuesta.fecha && !it.esUsuario }) {
                    historial += respuesta
                }

                burbuja = null
                RespuestaEnCurso.olvidarTerminada()
                habilitar(true)
                bajar()
            }
        }
    }

    /** Gemini espera que la conversación empiece con un mensaje del usuario. */
    private fun aContenido(mensajes: List<MensajeChat>): Array<Content> =
        mensajes.dropWhile { !it.esUsuario }
            .map { mensaje ->
                content(role = if (mensaje.esUsuario) "user" else "model") { text(mensaje.texto) }
            }
            .toTypedArray()

    private fun instrucciones(): String = buildString {
        appendLine("Eres Gamora AI, el asistente financiero de Gamora, una app de finanzas personales para personas en México y Estados Unidos.")
        // Responde en el idioma de la app (Perfil › Idioma), aunque estas instrucciones estén en español.
        val idioma = if (localeApp().language == "en") "inglés" else "español"
        appendLine("Responde siempre en $idioma, con un tono cercano y claro, en respuestas breves (máximo 2 o 3 párrafos o una lista corta).")
        appendLine("No uses formato Markdown (sin asteriscos ni #); para listas usa guiones simples.")
        appendLine("Usa la moneda de la persona (${Moneda.actual}).")
        appendLine("Recuerda lo que la persona te ha contado en la conversación (planes, situación, gustos) y úsalo en tus respuestas.")
        appendLine("No des asesoría de inversión personalizada ni recomiendes productos financieros específicos; sugiere consultar a un profesional cuando aplique.")
        appendLine("Si te preguntan algo ajeno a las finanzas personales, redirige la conversación amablemente.")

        if (iaAutorizada) {
            appendLine()
            appendLine("Basa tus recomendaciones en los datos reales de la persona: cita categorías, montos y movimientos concretos, y propone acciones con cifras.")
            appendLine("Datos financieros actuales:")
            append(
                construirContextoFinanciero(
                    GamoraTransactionStore.movements,
                    GamoraGoalStore.goals,
                    presupuestoCentavos,
                    nombre = { it.nombre(requireContext()) }
                )
            )
        } else {
            appendLine("No tienes acceso a sus datos financieros porque no lo ha autorizado; da consejos generales y, si pide un análisis de sus gastos, explícale que puede activarlo en Perfil › Preferencias de inteligencia artificial.")
        }
    }

    /** Explica el fallo en palabras simples; en la versión de depuración agrega el error técnico. */
    private fun confirmarBorrado() {
        dialogo(requireContext(), IconoDialogo.ELIMINAR)
            .setTitle(texto(R.string.chatbot_borrar_conversacion))
            .setMessage(texto(R.string.chatbot_gamora_ai_olvidara_todo))
            .setNegativeButton(texto(R.string.import_review_cancelar), null)
            .setPositiveButton(texto(R.string.chatbot_borrar)) { _, _ ->
                ChatRepository.borrarTodo(
                    onSuccess = {
                        if (!isAdded || view == null) return@borrarTodo
                        historial.clear()
                        // El saludo inicial (primer hijo del XML) se conserva.
                        contenedor.removeViews(1, contenedor.childCount - 1)
                        sugerencias.visibility = View.VISIBLE
                    },
                    onError = { mensaje ->
                        if (isAdded) agregarBurbuja(mensaje, false)
                    }
                )
            }
            .show()
    }

    private fun habilitar(activo: Boolean) {
        esperando = !activo
        botonEnviar.isEnabled = activo
        botonEnviar.alpha = if (activo) 1f else 0.5f
    }

    private fun bajar(animado: Boolean = true) = scroll.post {
        if (animado) scroll.fullScroll(View.FOCUS_DOWN)
        else scroll.scrollTo(0, contenedor.height)
    }

    private var indicador: LinearLayout? = null
    private var etiquetaIndicador: TextView? = null

    /** Burbuja de Gamora AI con "Escribiendo" y tres puntos que laten mientras se espera la respuesta. */
    private fun mostrarIndicador(aviso: String) {
        val etiqueta = aviso.replace("…", "").trim()
        // Si la pantalla se volvió a crear, la burbuja anterior ya no está en este contenedor.
        if (indicador?.parent === contenedor) {
            etiquetaIndicador?.text = etiqueta
            return
        }
        val contexto = requireContext()
        val colorPunto = ContextCompat.getColor(contexto, R.color.gamora_accent)

        val burbuja = LinearLayout(contexto).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ContextCompat.getDrawable(contexto, R.drawable.bg_chat_message)
            contentDescription = etiqueta
        }
        etiquetaIndicador = TextView(contexto).apply {
            text = etiqueta
            textSize = 15f
            setTextColor(ContextCompat.getColor(contexto, R.color.gamora_text_secondary))
        }
        burbuja.addView(etiquetaIndicador)

        val animaciones = (0 until 3).map { i ->
            val punto = View(contexto).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorPunto)
                }
                alpha = 0.3f
            }
            burbuja.addView(punto, LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginStart = dp(if (i == 0) 10 else 5) })
            ObjectAnimator.ofFloat(punto, View.ALPHA, 0.3f, 1f).apply {
                duration = 450
                startDelay = i * 150L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
        }
        // Las animaciones viven solo mientras la burbuja está en pantalla.
        burbuja.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = animaciones.forEach { it.start() }
            override fun onViewDetachedFromWindow(v: View) = animaciones.forEach { it.cancel() }
        })

        contenedor.addView(
            burbuja,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                gravity = Gravity.START
            }
        )
        indicador = burbuja
    }

    private fun quitarIndicador() {
        indicador?.let { (it.parent as? ViewGroup)?.removeView(it) }
        indicador = null
        etiquetaIndicador = null
    }

    private fun agregarBurbuja(mensaje: String, esUsuario: Boolean): TextView {
        val contexto = requireContext()

        val burbuja = TextView(contexto).apply {
            text = mensaje
            textSize = 15f
            setLineSpacing(dp(3).toFloat(), 1f)
            maxWidth = (resources.displayMetrics.widthPixels * 0.78).toInt()
            setTextIsSelectable(true)
            setTextColor(
                ContextCompat.getColor(
                    contexto,
                    if (esUsuario) R.color.gamora_on_accent else R.color.gamora_text_primary
                )
            )
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ContextCompat.getDrawable(
                contexto,
                if (esUsuario) R.drawable.bg_chat_user_message else R.drawable.bg_chat_message
            )
        }

        contenedor.addView(
            burbuja,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                gravity = if (esUsuario) Gravity.END else Gravity.START
            }
        )

        return burbuja
    }

}
