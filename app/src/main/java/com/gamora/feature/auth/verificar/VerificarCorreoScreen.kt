package com.gamora.feature.auth.verificar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.gamora.MainActivity
import com.gamora.R
import com.gamora.core.auth.AuthRepository
import com.gamora.core.texto
import com.gamora.feature.home.HomeActivity
import com.google.android.material.button.MaterialButton

/**
 * "Revisa tu correo": las cuentas con correo y contraseña no entran a Gamora hasta abrir el enlace
 * que Firebase envía. Así nadie puede registrar un correo ajeno y dejarle datos a su dueño.
 */
class VerificarCorreoScreen : AppCompatActivity() {

    private lateinit var btnYaVerifique: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_verificar_correo)

        findViewById<TextView>(R.id.txtCorreo).text =
            texto(R.string.verificar_correo_enviado_a, AuthRepository.obtenerCorreo().orEmpty())

        btnYaVerifique = findViewById(R.id.btnYaVerifique)
        btnYaVerifique.setOnClickListener { comprobar(avisarSiFalta = true) }

        val btnReenviar = findViewById<MaterialButton>(R.id.btnReenviar)
        btnReenviar.setOnClickListener {
            btnReenviar.isEnabled = false
            AuthRepository.reenviarVerificacion(
                onSuccess = { mensaje(texto(R.string.verificar_correo_reenviado)) },
                onError = {
                    btnReenviar.isEnabled = true
                    mensaje(it)
                }
            )
        }

        findViewById<MaterialButton>(R.id.btnOtraCuenta).setOnClickListener {
            AuthRepository.cerrarSesion()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        // Al volver del navegador o del correo, revisa sin que la persona tenga que tocar nada.
        if (AuthRepository.obtenerUid() == null) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        } else {
            comprobar(avisarSiFalta = false)
        }
    }

    private fun comprobar(avisarSiFalta: Boolean) {
        btnYaVerifique.isEnabled = false
        AuthRepository.comprobarVerificacion(
            this,
            onResultado = { verificado ->
                if (verificado) {
                    startActivity(
                        Intent(this, HomeActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                } else {
                    btnYaVerifique.isEnabled = true
                    if (avisarSiFalta) mensaje(texto(R.string.verificar_correo_aun_no))
                }
            },
            onError = {
                btnYaVerifique.isEnabled = true
                if (avisarSiFalta) mensaje(it)
            }
        )
    }

    private fun mensaje(texto: String) = Toast.makeText(this, texto, Toast.LENGTH_LONG).show()

    companion object {
        /** Abre Inicio si el correo ya está verificado; si no, esta pantalla. */
        fun entrar(context: Context) {
            val destino = if (AuthRepository.correoVerificado()) HomeActivity::class.java else VerificarCorreoScreen::class.java
            context.startActivity(
                Intent(context, destino).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        }
    }
}
