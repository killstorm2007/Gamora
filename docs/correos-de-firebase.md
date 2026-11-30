# Correos de Firebase Auth (verificación y contraseña)

Firebase **no deja editar el texto** de estos correos desde la consola (lo bloquea para evitar spam:
al pegar un mensaje propio sale "no se puede guardar"). Los textos son los de Google, ya traducidos.

## Lo que sí se configura

- **Idioma:** la app pide cada correo en el idioma de la app (`AuthRepository.usarIdiomaDeLaApp`), así
  que llega en español o en inglés sin tocar la consola. En la consola (Authentication › Templates ›
  "Idioma de la plantilla") se puede dejar **Español** como respaldo.
- **Nombre del remitente** (ícono de lápiz junto a "Remitente"): `Gamora`, si la consola lo permite.
- **Responder a:** el correo de soporte de Gamora.

## Para personalizar el texto más adelante

Hace falta un servidor (plan Blaze): generar los enlaces con el Admin SDK
(`generatePasswordResetLink`, `generateEmailVerificationLink`) y enviarlos con un servicio de correo
propio, con el diseño y el texto de Gamora. Otra opción es un dominio propio para el remitente
(Authentication › Templates › personalizar dominio, con registros DNS).
