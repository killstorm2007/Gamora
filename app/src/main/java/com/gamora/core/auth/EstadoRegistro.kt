package com.gamora.core.auth

/** En qué punto del registro está la cuenta con la sesión abierta. */
enum class EstadoRegistro {
    /** Aún no se abre el enlace del correo. */
    FALTA_VERIFICAR,

    /** Verificada y sin perfil, pero este teléfono guardó los datos del registro: se crea solo. */
    CREAR_PERFIL,

    /** Verificada y sin perfil ni datos guardados (se registró en otro teléfono o reinstaló): se piden. */
    FALTAN_DATOS,

    /** Tiene perfil: puede entrar. */
    LISTO
}

/**
 * Una cuenta verificada sin perfil **no** se borra: casi siempre es un registro que se terminó en otro
 * teléfono. Solo se borra la que este teléfono anotó como eliminación pendiente.
 */
fun estadoRegistro(correoVerificado: Boolean, perfilExiste: Boolean, datosGuardados: Boolean): EstadoRegistro = when {
    !correoVerificado -> EstadoRegistro.FALTA_VERIFICAR
    perfilExiste -> EstadoRegistro.LISTO
    datosGuardados -> EstadoRegistro.CREAR_PERFIL
    else -> EstadoRegistro.FALTAN_DATOS
}
