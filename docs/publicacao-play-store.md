# Publicação na Play Store

O app publicado é o Kotlin (`kotlin/`), pacote `com.torugotozzo.TozzoUk`. O pacote não muda depois do primeiro envio.

## Chave

Decisão do usuário (2026-12-25), no lugar da que está no [design](superpowers/specs/2026-10-20-app-kotlin-design.md): **chave nova**, sem reaproveitar a do app React Native.

- **Chave de assinatura:** o Google gera e guarda. No primeiro envio, em **Assinatura de apps**, aceite a opção padrão.
- **Chave de envio (upload):** a nossa. Fica em `~/chave-play-store/` no computador do usuário, fora do repositório, com uma cópia em outro lugar seguro. Se ela se perder, dá para pedir a troca na Play Console.

O build lê `kotlin/keystore.properties` (ignorado pelo Git), que pode ser um link para o arquivo dessa pasta:

```properties
TOZZO_KEYSTORE_FILE=/caminho/absoluto/tozzo-upload.jks
TOZZO_KEYSTORE_PASSWORD=...
TOZZO_KEY_ALIAS=...
TOZZO_KEY_PASSWORD=...
```

Em um CI, os mesmos nomes valem como variáveis de ambiente. Sem nenhum deles, o build de release sai sem assinatura.

O app novo **não instala por cima do React Native**, porque a assinatura é outra. Em um aparelho com o app antigo: sincronizar, desinstalar e só então instalar o novo. Antes disso, confira se os dados do estabelecimento existem no servidor que o app novo usa (ver [Servidor](#servidor)).

## Gerar o arquivo

```bash
cd kotlin
./gradlew :app:bundleRelease
```

O arquivo sai em `kotlin/app/build/outputs/bundle/release/app-release.aab`. Aumente o `versionCode` em `kotlin/app/build.gradle.kts` a cada envio.

## Login com Google

No projeto do Google Cloud que já atende o login do site, crie um cliente OAuth **Android** para cada certificado que assina o app:

| Build | Pacote | SHA-1 |
|---|---|---|
| Play Store | `com.torugotozzo.TozzoUk` | o de Assinatura de apps, na Play Console |
| Release local | `com.torugotozzo.TozzoUk` | o da chave de envio |
| Debug | `com.torugotozzo.TozzoUk.debug` | o da `debug.keystore` da máquina |

O app pede o token para o client ID **web** (`GOOGLE_WEB_CLIENT_ID`), que a API já aceita. Os IDs Android não entram no código nem na API.

## Regras da loja que o código segue

- **Pagamento:** o app não vende nada e não tem link que leve à página de planos. Texto dizendo que a mudança de plano é no site é permitido. [Regra](https://support.google.com/googleplay/android-developer/answer/10281818?hl=en).
- **Exclusão de conta:** Configurações abre `/excluir-conta`, no site. [Regra](https://support.google.com/googleplay/android-developer/answer/13327111?hl=en).
- **Atualização:** na versão da loja, só pela Play Store. A atualização por `latest.json` prevista no design não pode ir nessa versão.

## Servidor

O release usa a API e o site da **dev**, porque a produção ainda roda a API antiga, sem `/v1`. Trocar de servidor muda `API_BASE_URL`, `WEB_BASE_URL` e `MEDIA_BASE_URL`, e exige recriar a conta do revisor no servidor novo.
