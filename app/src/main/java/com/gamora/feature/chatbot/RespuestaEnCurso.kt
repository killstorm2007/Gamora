package com.gamora.feature.chatbot

import android.os.SystemClock
import android.util.Log
import com.gamora.R
import com.gamora.core.auth.AuthRepository
import com.gamora.core.texto
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.RequestOptions
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.timeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds

/**
 * La respuesta de Gamora AI que se está escribiendo. Vive fuera de la pantalla del chat:
 * si la persona sale a mitad de la respuesta, Gemini termina, la respuesta se guarda en el
 * historial y, al volver, la pantalla se engancha a ella (o la encuentra ya guardada).
 */
object RespuestaEnCurso {

    data class Estado(
        val texto: String,
        val terminada: Boolean = false,
        // La respuesta completa (para la memoria de la conversación); null si falló.
        val respuesta: MensajeChat? = null,
        // Aún no llega texto de Gemini: [texto] es el aviso ("Escribiendo…") y se muestra la animación.
        val esperando: Boolean = false
    )

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _estado = MutableStateFlow<Estado?>(null)

    /** null: no hay ninguna respuesta pendiente ni recién terminada sin mostrar. */
    val estado: StateFlow<Estado?> = _estado

    val enCurso: Boolean get() = _estado.value?.terminada == false

    private var trabajo: Job? = null

    // Cuenta que hizo la pregunta: la respuesta lleva sus datos financieros y solo es de ella.
    private var uidDeLaPregunta: String? = null

    init {
        // Si la sesión cambia (cerrar sesión, eliminar cuenta, otra cuenta), la respuesta pendiente
        // se descarta: no se guarda ni se muestra en la cuenta que entre después.
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            if (uidDeLaPregunta != null && auth.currentUser?.uid != uidDeLaPregunta) descartar()
        }
    }

    private fun descartar() {
        trabajo?.cancel()
        trabajo = null
        uidDeLaPregunta = null
        _estado.value = null
    }

    fun iniciar(conversacion: List<Content>, instrucciones: String) {
        if (enCurso) return
        val uid = AuthRepository.obtenerUid() ?: return
        uidDeLaPregunta = uid
        _estado.value = Estado(texto(R.string.chatbot_escribiendo), esperando = true)

        trabajo = alcance.launch {
            val final = runCatching {
                generarConRespaldo(
                    conversacion, instrucciones,
                    alEsperar = { aviso -> _estado.value = Estado(aviso, esperando = true) }
                ) { parcial -> _estado.value = Estado(parcial) }
            }.fold(
                onSuccess = { respuesta ->
                    val mensaje = MensajeChat(esUsuario = false, texto = respuesta)
                    // Solo se guarda si sigue la misma cuenta (ver la comprobación de abajo).
                    if (AuthRepository.obtenerUid() == uid) ChatRepository.guardar(mensaje, uid)
                    Estado(respuesta, terminada = true, respuesta = mensaje)
                },
                onFailure = { error ->
                    Log.w("RespuestaEnCurso", "Error al consultar Gemini", error)
                    Estado(mensajeDeErrorIa(error), terminada = true)
                }
            )
            // Segunda barrera por si la sesión cambió justo al terminar.
            if (AuthRepository.obtenerUid() != uid) {
                descartar()
                return@launch
            }
            // uidDeLaPregunta se conserva hasta que la pantalla la muestre: si antes cambia la
            // cuenta, el listener la descarta y la siguiente cuenta no la ve.
            _estado.value = final
        }
    }

    /** La pantalla ya mostró la respuesta terminada (o la cargó del historial). */
    fun olvidarTerminada() {
        if (_estado.value?.terminada == true) {
            _estado.value = null
            uidDeLaPregunta = null
        }
    }

    // Para el chat va primero el modelo ligero: en las pruebas (nov 2026) gemini-3.8-flash y
    // gemini-3.5-flash no respondieron en 45 s ni sin streaming; los demás quedan de respaldo.
    // El lector de estados de cuenta sigue usando [MODELOS_GEMINI].
    private val MODELOS_CHAT = listOf("gemini-3.5-flash-lite") + (MODELOS_GEMINI - "gemini-3.5-flash-lite")

    /** Cómo se le pide la respuesta a un modelo. */
    private enum class Forma {
        // Se muestra mientras se escribe y piensa poco: lo más rápido cuando funciona.
        RAPIDA,
        // Respuesta completa de una vez, sin ajustes: la forma original, de respaldo.
        CLASICA
    }

    // Sin la primera parte (o sin una parte nueva) en este tiempo, se cambia de forma o de modelo
    // en lugar de dejar a la persona esperando los 3 minutos que espera la librería por defecto.
    private val ESPERA_POR_PARTE = 20.seconds
    private val ESPERA_CLASICA = 45.seconds

    /**
     * Prueba cada modelo de [MODELOS_CHAT], primero en forma [Forma.RAPIDA] y, si no responde a
     * tiempo, en [Forma.CLASICA]. Si uno está saturado reintenta con espera; si no existe en el
     * proyecto, pasa al siguiente. Cualquier otro error se lanza de inmediato.
     */
    @OptIn(FlowPreview::class)
    private suspend fun generarConRespaldo(
        conversacion: List<Content>,
        instrucciones: String,
        alEsperar: (String) -> Unit,
        alAvanzar: (String) -> Unit
    ): String {
        var ultimoError: Throwable? = null
        // Tiempos en el log (filtro "RespuestaEnCurso"): cuánto tarda la primera parte y la respuesta completa.
        val inicio = SystemClock.elapsedRealtime()

        modelos@ for (modelo in MODELOS_CHAT) {
            formas@ for (forma in Forma.entries) {
                for (intento in 0 until 2) {
                    val recibido = StringBuilder()
                    val alRecibir: (GenerateContentResponse) -> Unit = { parte ->
                        parte.text?.let {
                            if (recibido.isEmpty()) {
                                Log.i("RespuestaEnCurso", "$modelo ($forma): primera parte en ${SystemClock.elapsedRealtime() - inicio} ms")
                            }
                            recibido.append(it)
                            alAvanzar(recibido.toString().trimStart())
                        }
                    }

                    try {
                        val generador = crearModelo(modelo, instrucciones, pensamientoBajo = forma == Forma.RAPIDA)
                        when (forma) {
                            Forma.RAPIDA -> generador.generateContentStream(conversacion)
                                .timeout(ESPERA_POR_PARTE)
                                .collect(alRecibir)

                            Forma.CLASICA -> alRecibir(withTimeout(ESPERA_CLASICA) { generador.generateContent(conversacion) })
                        }
                        Log.i("RespuestaEnCurso", "$modelo ($forma): respuesta completa en ${SystemClock.elapsedRealtime() - inicio} ms")
                        return recibido.toString().trim().ifBlank { null }
                            ?: error("Gemini devolvió una respuesta vacía.")
                    } catch (error: TimeoutCancellationException) {
                        Log.w("RespuestaEnCurso", "$modelo ($forma) no respondió a tiempo")
                        ultimoError = IllegalStateException("Gemini no respondió a tiempo.", error)
                        // A media respuesta no se reintenta: se duplicaría el texto.
                        if (recibido.isNotEmpty()) throw ultimoError
                        continue@formas
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        ultimoError = error

                        // Si ya se mostró parte de la respuesta, reintentar la duplicaría.
                        if (recibido.isNotEmpty()) throw error

                        when {
                            estaSaturado(error) -> {
                                Log.w("RespuestaEnCurso", "$modelo saturado (intento ${intento + 1})", error)
                                alEsperar(texto(R.string.chatbot_escribiendo_hay_mucha_demanda))
                                delay(1500L * (intento + 1))
                            }

                            // Un modelo de respaldo que no existe en el proyecto: probar el siguiente.
                            modelo != MODELOS_CHAT.first() && noDisponible(error) -> continue@modelos

                            else -> throw error
                        }
                    }
                }
            }
        }

        throw ultimoError ?: IllegalStateException("No hay modelos disponibles.")
    }

    // Tokens de App Check de un solo uso: un token interceptado no sirve para hacer más llamadas.
    private fun crearModelo(modelo: String, instrucciones: String, pensamientoBajo: Boolean) =
        Firebase.ai(backend = GenerativeBackend.googleAI(), useLimitedUseAppCheckTokens = true)
            .generativeModel(
                modelName = modelo,
                systemInstruction = content { text(instrucciones) },
                // Respuestas cortas de finanzas personales: pensar poco responde más rápido.
                generationConfig = if (pensamientoBajo) generationConfig {
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                } else null,
                // Límite de respaldo por si los de arriba no alcanzan a cortar.
                requestOptions = RequestOptions(timeoutInMillis = 60.seconds.inWholeMilliseconds)
            )

    private fun mensajeDeErrorIa(error: Throwable): String {
        val tecnico = generateSequence(error) { it.cause }
            .joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message}" }

        val amigable = when {
            tecnico.contains("ServiceDisabled", true) ||
                    tecnico.contains("API has not been used", true) ||
                    tecnico.contains("is disabled", true) ||
                    tecnico.contains("SERVICE_DISABLED", true) ->
                texto(R.string.chatbot_el_asistente_todavia_no)

            tecnico.contains("not found", true) ||
                    tecnico.contains("NOT_FOUND", true) ||
                    tecnico.contains("is not supported", true) ->
                texto(R.string.chatbot_el_modelo_de_ia)

            estaSaturado(error) ->
                texto(R.string.chatbot_el_asistente_tiene_mucha)

            tecnico.contains("quota", true) || tecnico.contains("RESOURCE_EXHAUSTED", true) ->
                texto(R.string.chatbot_se_alcanzo_el_limite)

            tecnico.contains("App Check", true) ->
                texto(R.string.chatbot_la_app_no_paso)

            tecnico.contains("Unable to resolve host", true) || tecnico.contains("timeout", true) ->
                texto(R.string.chatbot_no_hay_conexion_a)

            else -> texto(R.string.chatbot_no_pude_responder_en)
        }

        val depurable = (FirebaseApp.getInstance().applicationContext.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

        return if (depurable) texto(R.string.chatbot_n_n_detalle_tecnico, amigable, tecnico) else amigable
    }
}
