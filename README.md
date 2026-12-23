# Música Livre — Android

Player de áudio local, offline e sem anúncios. Projeto Android nativo em Kotlin + Jetpack Compose + AndroidX Media3.

## Recursos
- Biblioteca lida do MediaStore do próprio aparelho (sem acesso amplo a pastas).
- Lista alfabética por título, ignorando maiúsculas/minúsculas.
- Reprodução em ordem alfabética ou aleatória.
- Em modo aleatório, o comando anterior usa a ordem de reprodução embaralhada do ExoPlayer, em vez de sortear outra faixa.
- Próxima, anterior, pausar/continuar e parar.
- Serviço MediaSession para controles de mídia do Android e reprodução em segundo plano/notificação.
- Sem internet, conta, anúncios ou API externa.

## Como gerar o APK
1. Instale o Android Studio (versão recente) e o Android SDK Platform 35.
2. Abra esta pasta (`MusicaLivre`) no Android Studio.
3. Aguarde a sincronização do Gradle e aceite a instalação dos componentes solicitados.
4. Selecione **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. O APK de depuração será gerado em `app/build/outputs/apk/debug/app-debug.apk`.
6. Instale no Android e permita o acesso às músicas quando solicitado.

## Requisitos de compilação
- JDK 17 ou superior (Android Studio gerencia o JDK recomendado).
- Android Gradle Plugin 8.7.3 / Gradle 8.9.
- SDK Android 35.

## Observação
Este ambiente de criação não possui Android SDK nem Gradle instalados; portanto, o código-fonte foi preparado, mas não foi possível compilar nem testar um APK aqui. A primeira compilação deve ser feita no Android Studio. O projeto solicita somente permissão de leitura de áudio adequada à versão do Android.
