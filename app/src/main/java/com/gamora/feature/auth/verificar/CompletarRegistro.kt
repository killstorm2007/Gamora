package com.gamora.feature.auth.verificar

import android.text.InputFilter
import android.text.InputType
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.gamora.R
import com.gamora.core.auth.AuthRepository
import com.gamora.core.auth.ConsentData
import com.gamora.core.texto
import com.gamora.core.ui.IconoDialogo
import com.gamora.core.ui.contenidoDesplazable
import com.gamora.core.ui.dialogo
import com.gamora.core.ui.enCampo
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.textfield.TextInputEditText

/**
 * Cuenta verificada que aún no tiene perfil: los datos del registro se quedaron en otro teléfono (o se
 * reinstaló la app). Se piden otra vez el nombre y los consentimientos.
 */
internal fun AppCompatActivity.mostrarCompletarRegistro(alTerminar: () -> Unit, alCancelar: () -> Unit) {
    val contenedor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    fun campo(@StringRes etiqueta: Int) = TextInputEditText(this).apply {
        hint = texto(etiqueta)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        maxLines = 1
        filters = arrayOf(InputFilter.LengthFilter(60))
        contenedor.addView(enCampo())
    }

    fun casilla(@StringRes etiqueta: Int) = MaterialCheckBox(this).apply {
        text = texto(etiqueta)
        contenedor.addView(this)
    }

    val nombre = campo(R.string.register_screen_nombre)
    val paterno = campo(R.string.register_screen_apellido_paterno)
    val materno = campo(R.string.register_screen_apellido_materno)
    val terminos = casilla(R.string.continuar_con_google_acepto_los_terminos_y)
    val privacidad = casilla(R.string.continuar_con_google_he_leido_la_politica)
    val analitica = casilla(R.string.continuar_con_google_autorizo_la_analitica_de)
    val ia = casilla(R.string.continuar_con_google_autorizo_que_el_asistente)

    fun aviso(mensaje: String) = Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show()

    val ventana = dialogo(this, IconoDialogo.PERFIL)
        .setTitle(R.string.completar_registro_titulo)
        .setView(contenidoDesplazable(this, texto(R.string.completar_registro_mensaje), contenedor))
        .setCancelable(false)
        .setNegativeButton(R.string.verificar_correo_otra_cuenta) { _, _ -> alCancelar() }
        .setPositiveButton(R.string.completar_registro_continuar, null)
        .create()

    ventana.setOnShowListener {
        val continuar = ventana.getButton(AlertDialog.BUTTON_POSITIVE)

        continuar.setOnClickListener {
            val campos = listOf(nombre, paterno, materno).map { it.text?.toString()?.trim().orEmpty() }

            if (campos.any { it.isEmpty() }) {
                aviso(texto(R.string.register_completa_todos_los_campos))
                return@setOnClickListener
            }
            if (!terminos.isChecked || !privacidad.isChecked) {
                aviso(texto(R.string.continuar_con_google_debes_aceptar_los_terminos))
                return@setOnClickListener
            }

            continuar.isEnabled = false

            AuthRepository.completarRegistro(
                this,
                nombre = campos[0],
                apellidoPaterno = campos[1],
                apellidoMaterno = campos[2],
                consentimientos = ConsentData(true, true, analitica.isChecked, ia.isChecked),
                onSuccess = {
                    ventana.dismiss()
                    alTerminar()
                },
                onError = {
                    continuar.isEnabled = true
                    aviso(it)
                }
            )
        }
    }

    ventana.show()
}
