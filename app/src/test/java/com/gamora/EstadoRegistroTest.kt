package com.gamora

import com.gamora.core.auth.EstadoRegistro
import com.gamora.core.auth.estadoRegistro
import org.junit.Assert.assertEquals
import org.junit.Test

class EstadoRegistroTest {

    @Test
    fun verificadaEnOtroTelefonoPideLosDatosEnVezDeBorrarse() {
        assertEquals(
            EstadoRegistro.FALTAN_DATOS,
            estadoRegistro(correoVerificado = true, perfilExiste = false, datosGuardados = false)
        )
    }

    @Test
    fun conLosDatosEnEsteTelefonoElPerfilSeCreaSolo() {
        assertEquals(
            EstadoRegistro.CREAR_PERFIL,
            estadoRegistro(correoVerificado = true, perfilExiste = false, datosGuardados = true)
        )
    }

    @Test
    fun siElPerfilYaExisteNoSeVuelveACrear() {
        assertEquals(
            EstadoRegistro.LISTO,
            estadoRegistro(correoVerificado = true, perfilExiste = true, datosGuardados = true)
        )
    }

    @Test
    fun sinVerificarNoEntra() {
        for (perfil in listOf(true, false)) for (datos in listOf(true, false)) {
            assertEquals(EstadoRegistro.FALTA_VERIFICAR, estadoRegistro(false, perfil, datos))
        }
    }
}
