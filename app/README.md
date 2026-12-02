# Pluralis para Android e iOS

O aplicativo Flutter abre a interface do Pluralis em uma visualização web interna. Ele usa o mesmo servidor, login e telas da versão web, incluindo registros, chat, glossário, equipe, relatórios e PEI. As sessões do app e do navegador são separadas. As mudanças publicadas no servidor aparecem no aplicativo sem recompilar suas telas.

A conexão usa HTTPS. O app só concede acesso à câmera e ao microfone à origem configurada do Pluralis. Permissões de mídia são solicitadas quando usadas. Os PDFs, documentos e anexos gerados no site podem ser abertos no painel de compartilhamento do aparelho, onde é possível escolher um destino ou salvar o arquivo.

## Executar para teste

Na pasta do app, use o Flutter configurado no projeto:

```sh
flutter pub get
flutter devices
flutter run -d ID_DO_APARELHO
```

O servidor padrão é `https://pluralis.page`. Para testar outra publicação HTTPS:

```sh
flutter run --dart-define=PLURALIS_URL=https://teste.exemplo.com
```

## Android

Gere um APK para instalar em um aparelho de teste:

```sh
flutter build apk --debug
```

O arquivo é gerado em `build/app/outputs/flutter-apk/app-debug.apk`. Para publicar, configure o identificador e a assinatura de distribuição Android.

## iOS

Em um Mac com Xcode, conecte um iPhone e use `flutter run`. Selecione a equipe de assinatura do projeto Runner no Xcode. Para distribuição, configure o identificador definitivo e o perfil de assinatura antes de usar `flutter build ipa`. O acesso à câmera e ao microfone na interface web integrada é suportado a partir do iOS 15.

## Verificação no aparelho

Entre com uma conta de teste, publique um registro com foto ou áudio, confira a transcrição e abra um anexo. Gere um relatório, exporte em PDF ou DOCX e confirme que o painel do aparelho oferece um destino. Abra o PEI e confira a navegação de volta para Documentos. O app depende da disponibilidade do servidor, assim como a versão web.
