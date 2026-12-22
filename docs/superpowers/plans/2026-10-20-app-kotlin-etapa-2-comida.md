# App Kotlin — Etapa 2 (Comida) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** o app Kotlin faz o trabalho de balcão de uma lanchonete inteira offline: vender, abrir e editar pedidos, cozinha, entregas, histórico de vendas e catálogo. A API passa a sincronizar COOK e DRIVER com dados filtrados por papel. Entram também as pendências obrigatórias da revisão final da etapa 1.

**Architecture:** toda tela lê do banco local (PowerSync) por consultas reativas e grava no banco local. A gravação vira uma op na fila, e o `UploadMapper` a traduz para o `POST /v1/sync/upload`. Uma op que precisa de mais que colunas (itens de um pedido, fechar, ação de entrega) usa colunas locais `*_json`, que o mapper embute na op. O servidor continua dono das regras. As ops novas chamam os mesmos serviços das rotas REST (`order.Service`), e as recusas aparecem explicadas na tela de recusas. Os repositórios falam com o banco por uma interface `LocalSql`. Os testes de JVM usam o SQLite real do Robolectric, com as mesmas tabelas.

**Tech Stack:** igual à etapa 1 (Kotlin 2.4.10, AGP 9.3.1, Compose + Material 3, Hilt, PowerSync `com.powersync:core:1.15.1`, Retrofit/OkHttp/kotlinx.serialization, DataStore + Tink, JUnit 5, Turbine, MockWebServer, Robolectric + Compose UI Test). Entra o **Coil 3** (`io.coil-kt.coil3:coil-compose` + `coil-network-okhttp`, Apache-2.0, já na stack do spec) para as imagens de produto. API: Go 1.26, huma, sqlc, pgx, PowerSync Service 1.26.1 (Sync Streams, edition 3).

**Spec:** `TozzoBurger/docs/superpowers/specs/2026-10-20-app-kotlin-design.md`. Ler antes: "Navegação e estrutura de telas", "Dados e sync" (inteira, em especial "Sync por papel"), "Plano e status" e "Ordem de trabalho", item 2. As pendências obrigatórias vêm de `TozzoBurger/.superpowers/sdd/2026-10-20-app-kotlin-etapa-1-base/final-review-report.md`, tabela "Deferred-minor and ruling triage" (as linhas **E2**) e recomendação 2.

**Referências de conteúdo das telas** (fora do Git, no scratchpad da sessão; copiar para `.superpowers/sdd/<este plano>/` no setup):
- `spec-web-comida.md`: o que cada página do web mostra e faz: Pedidos, Vendas, Cozinha, Entregas, Produtos e o modal de itens;
- `inventario-rn.md`: o que o app antigo fazia.

As duas cópias ficam em `/tmp/claude-1000/-home-torugo-TozzoUk/1f339eba-ca3d-4d26-a9e7-574f0d4226ce/scratchpad/`. O web manda nas regras e no conteúdo. O app antigo só serve de referência do fluxo de balcão.

## Global Constraints

- **Repos e branch:**
  - App em `TozzoBurger/kotlin/`, branch `dev`. **Não tocar** em `TozzoBurger/android/` nem no código RN.
  - API em `api-tozzo.uk`, branch `dev`. Ler `api-tozzo.uk/AGENTS.md`, `CONVENTIONS.md` e `TESTING.md` antes do primeiro task de API.
- **Commits:**
  - um commit local por task; `git add <arquivos>`, nunca `-A`;
  - não incluir nem reverter as mudanças do usuário que não são deste trabalho:
    - `TozzoBurger`: `docs/pendencias-alinhamento-api-web.md`, `CLAUDE.md`;
    - `api-tozzo.uk`: `TODO.md`, `bench/*`, `docs/superpowers/plans/2026-10-10-migracao-go.md`;
  - mensagens terminam com `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`;
  - push só no Task 12.
- **Dependências:** só MIT, BSD, ISC, Apache-2.0 ou MPL-2.0. Nada além da Tech Stack acima sem perguntar.
- **Ambiente:** `source /home/torugo/TozzoUk/dev-env.sh` antes de todo comando Gradle ou adb. **Gradle sempre limitado:** `systemd-run --user --scope -q -p MemoryMax=5G -p MemorySwapMax=0 ./gradlew --max-workers=2 …`, e `./gradlew --stop` no fim. O emulador só com o comando da memória do projeto (`android-emulator-safe-launch`), nunca sem limite. A máquina já travou uma vez.
- **Verificação Kotlin de todo task:** `./gradlew --max-workers=2 :app:testDebugUnitTest :app:lintDebug ktlintCheck detekt` sem falhas. A partir do Task 4, também `:app:assembleRelease`.
- **Verificação da API de todo task:**
  - `TEST_DATABASE_URL='postgres://test:test@127.0.0.1:5435/postgres?sslmode=disable' go test -race ./...`;
  - `go vet ./...` e `go tool staticcheck ./...` sem saída;
  - com o `api/openapi.yaml` regerado, se o repo tiver o comando (ver `TESTING.md`).
- **Textos:** código em inglês. Textos de interface só em `strings.xml`, nos 6 idiomas: `values/` (en), `values-pt-rBR/`, `values-es/`, `values-fr/`, `values-hi/`, `values-zh/`. O `StringsParityTest` precisa passar. Quando existir, usar o texto pt-BR do web (`front-tozzo.uk/src/i18n/locales/pt-BR.json`, citado no `spec-web-comida.md`).
- **Visual:**
  - tokens e componentes do pacote `ui/` da etapa 1: contorno preto de 1 dp, raio 8 dp, botões **sem elevação**;
  - listas em vez de tabelas;
  - colunas do web (Em preparo/Pronto, Aguardando/Entregando) viram abas no topo da tela;
  - formulários longos em tela cheia.
- **Dinheiro:** sempre `Long` em centavos, nunca `Double` nem `Float`. O `numeric` do banco chega como texto decimal (`"12.5"`, `"12.50"`, `"0"`) e se converte com `BigDecimal`. A exibição é em BRL no locale do app.
- **Banco local:** nenhuma consulta na thread principal. Listas grandes (vendas) com `LIMIT`. Ids novos são `UUID.randomUUID()`. Nunca apagar o banco para contornar erro. Mudança no `localSchema` só acrescenta colunas ou tabelas.
- **Sync:** o app **não** abre o SSE `/v1/events`, porque as mudanças chegam pelo PowerSync. Operações de administração não entram nesta etapa.
- **Decisões do usuário (2026-10-20):**
  - **sem o "adicional"** do app antigo: adicionais são produtos normais, como no web;
  - as contas de teste COOK e DRIVER são criadas pelo agente na dev, com o gerente de teste, no Task 12.
- **Rulings deste plano** (o custo se estiverem errados está no ledger):
  - **CUSTOMER deixa de sincronizar.** O spec manda o app mostrar "sem acesso" para esse papel, e hoje ele receberia o bucket inteiro do estabelecimento.
  - **Sem versão nas ops de entrega.** As ações de entrega que chegam pelo sync não conferem `expectedUpdatedAt`. Duas ações offline seguidas, como ASSIGN e depois START, se recusariam por versão. Por isso valem as checagens de estado (`DELIVERY_ALREADY_STARTED`, `ORDER_NOT_READY` etc.).
  - **Itens de pedido criados no aparelho levam o id do aparelho.** O servidor cria o item com esse id, para que o item exista com o mesmo id dos dois lados e possa ser editado ou mandado à cozinha ainda offline.
  - **Payment method na venda direta.** A tela Vender tem um seletor de pagamento opcional (padrão "Não informado"). A API aceita, e o fechamento de pedido do web já pede.

## Review Focus

- **Pedido criado offline e editado offline antes de subir** (item novo, item removido, quantidade alterada): as ops sobem em ordem e o servidor termina com os mesmos itens e ids do aparelho, sem `ORDER_ITEM_INVALID`. Teste no Task 2 (`TestUploadOrderEditedBeforeUpload`) e no Task 3 (`ordersPatchCarriesFullItemList`).
- **Duas ações de entrega offline seguidas** (ASSIGN e depois START): as duas se aplicam. Uma ação sobre um pedido já fechado no servidor é recusada com código e aparece explicada. Teste no Task 2 (`TestUploadDeliveryActionsInSequence`).
- **Preço vindo como texto decimal** (`"12.5"`, `"12.50"`, `"0"`, `"1234567.89"`, `null`, `"abc"`): centavos exatos, e o inválido vira `null` sem derrubar a tela. Teste no Task 5 (`MoneyTest`).
- **COOK ou DRIVER mandando uma op fora do papel** (venda, edição de produto, START de pedido de outro entregador): recusada com `ROLE_FORBIDDEN`, sem efeito. Um COOK nunca recebe vendas, e um DRIVER nunca recebe pedido de outro. Teste no Task 1 (regras de sync) e no Task 2 (upload).
- **Pedido fechado ou apagado no servidor enquanto o aparelho o edita offline:** a recusa (`ORDER_NOT_OPEN`, `ORDER_NOT_FOUND`) aparece na lista de recusas com texto traduzido e o nome do cliente do pedido, e o pedido volta ao estado do servidor. Teste no Task 3 (`RejectionMessagesTest`) e no Task 8.

---

### Task 1: API — sync por papel e colunas de entrega

Repo `api-tozzo.uk`.

**Files:**
- Modify: `deploy/powersync/sync-rules.yaml`
- Modify: `internal/devicesync/service.go` (`syncRoles`), `internal/devicesync/handlers.go` (`syncPolicy`, descrição do `createSyncToken`)
- Modify: `internal/device/handlers.go` (política do `registerDevice`)
- Create: `internal/devicesync/syncrules_test.go`
- Modify: `internal/devicesync/token_test.go`, `internal/device/*_test.go` (o teste de registro que já existe)
- Modify: `docs/superpowers/plans/migracao-go/fase-08-sync.md` (seção "Regras de sync": os streams por papel)

**Interfaces:**
- Produces, colunas novas na tabela local `orders`: `driver_id`, `external_driver_name`, `external_driver_phone`. Nenhuma outra tabela muda.
- Produces, quem recebe o quê:
  - stream `staff` (OWNER, MANAGER, EMPLOYEE): tudo o que o stream `establishment` de hoje manda, mais as colunas novas;
  - stream `kitchen` (COOK):
    - `product_types` e `products`;
    - `users` (id, name, role);
    - `orders` abertos (`"isOpen" = true AND "deletedAt" IS NULL`);
    - `order_items` desses pedidos;
    - nada de `sales`, `sale_items` ou `print_logs`;
  - stream `driver` (DRIVER):
    - `product_types` e `products`;
    - `orders` com `"isDelivery" = true AND "isOpen" = true AND "driverId" = auth.user_id()`;
    - `order_items` desses pedidos;
    - nada de `users`, `sales`, `sale_items` ou `print_logs`.
- Produces, papéis aceitos (sem CUSTOMER) em:
  - `syncRoles` = OWNER, MANAGER, EMPLOYEE, COOK, DRIVER;
  - `POST /v1/sync/token`, `POST /v1/sync/upload` e `POST /v1/devices`: OWNER, MANAGER, EMPLOYEE, COOK e DRIVER. Isso exige `Kitchen: true, Delivery: true` na política, porque o `authz.Authorize` recusa COOK e DRIVER sem esses flags.

- [ ] **Step 1: testes que falham.**
  - `token_test.go`: `TestSyncTokenRoles` com uma tabela por papel.
    - OWNER, MANAGER, EMPLOYEE, COOK e DRIVER recebem 200, e o token traz `role` e `sub` certos.
    - CUSTOMER recebe 403 `ROLE_FORBIDDEN`.
  - No teste de dispositivos: COOK e DRIVER registram com 201.
- [ ] **Step 2: rodar.** `go test ./internal/devicesync/ ./internal/device/ -run 'TestSyncTokenRoles|Register'`. Esperado: FAIL, porque COOK e DRIVER recebem 403.
- [ ] **Step 3: ampliar `syncRoles`, `syncPolicy` e a política do `registerDevice`.**
  - Mudar `syncRoles`, `syncPolicy` (com `Kitchen: true, Delivery: true`) e a política do `registerDevice` para os cinco papéis.
  - Trocar o comentário de `syncRoles`: "staff and the kitchen and delivery roles; a customer has no app access".
  - Atualizar a `Description` do `createSyncToken`, que hoje diz "Not for COOK and DRIVER".
- [ ] **Step 4: reescrever `sync-rules.yaml` com três streams `auto_subscribe`.**
  - Cada stream tem uma condição de papel por `auth.parameter('role')` e o filtro `"establishmentId" = auth.parameter('est')` em **toda** query.
  - Itens de pedido do COOK e do DRIVER: `"orderId" IN (SELECT id FROM "TB_ORDERS" WHERE …)`, que o PowerSync 1.26 aceita em Sync Streams. Se o serviço recusar a subquery, usar a forma de join documentada na versão 1.26.
  - Atualizar o comentário do topo, que hoje diz "One stream".
- [ ] **Step 5: `syncrules_test.go`.** Lê o YAML com `gopkg.in/yaml.v3` ou o parser que o repo já usa (conferir no `go.mod`; não acrescentar módulo novo) e confere:
  - `TestSyncRulesScopeEveryQuery`: toda query de todo stream contém `auth.parameter('est')`;
  - `TestSyncRulesKitchenHasNoSales`: o stream do COOK não lê `TB_SALES`, `RL_SALE_PRODUCT` nem `TB_PRINT_LOGS`;
  - `TestSyncRulesDriverOwnOrders`: as queries de `TB_ORDERS` e `RL_ORDER_PRODUCT` do stream do DRIVER contêm `auth.user_id()`;
  - `TestSyncRulesRoles`: cada stream filtra pelo papel certo, e nenhum stream aceita `CUSTOMER`.
- [ ] **Step 6: validar o YAML no serviço de verdade.** Subir só o PowerSync localmente, sem replicação:

  ```bash
  docker run --rm -v "$PWD/deploy/powersync:/config" journeyapps/powersync-service:1.26.1 validate -c /config/config.yaml
  ```

  Se a imagem não tiver o subcomando `validate`, registrar no relatório e deixar a validação para o Task 12 (logs do serviço na VM depois do deploy).
- [ ] **Step 7: rodar a verificação da API** (Global Constraints).
- [ ] **Step 8: atualizar `fase-08-sync.md` e commitar.**

  ```bash
  git commit -m "feat(sync): per-role streams for cooks and drivers, delivery columns"
  ```

---

### Task 2: API — ops de cozinha e de entrega, e itens com id do aparelho

Repo `api-tozzo.uk`.

**Files:**
- Modify: `internal/devicesync/ops.go` (`orderLine`, `orderData`, `dispatch`, `patchOrder`, `mirrored`)
- Modify: `internal/order/service.go`:
  - `ItemInput`;
  - `Create`;
  - `replaceItems`;
  - uma variante de `DeliveryAction` sem versão, só para o sync.
- Modify: `internal/order/delivery.go`
- Modify: `internal/devicesync/upload_test.go`
- Modify: `api/openapi.yaml` (descrição do `uploadSyncOps`: tabelas e campos aceitos, por papel)
- Modify: `docs/superpowers/plans/migracao-go/fase-08-sync.md` (tabela de ops aceitas)

**Interfaces:**
- Consumes: os papéis aceitos no Task 1.
- Produces, linha de itens de `orders` PUT/PATCH no sync: `{"id": "<uuid do aparelho>", "product_id": "...", "quantity": n}`.
  - Num PATCH, uma linha cujo `id` já é item do pedido edita esse item.
  - Uma linha cujo `id` não é item do pedido cria um item novo com esse id. Precisa ser UUID; outro formato dá `SYNC_OP_INVALID`.
  - Num PUT, toda linha com `id` cria o item com esse id.
  - Um id já usado por item de outro pedido dá `ORDER_ITEM_INVALID`.
  - Na REST, nada muda: um `id` desconhecido continua dando `ORDER_ITEM_INVALID`.
- Produces, op de entrega: `orders` PATCH com `data.delivery`, sempre sozinha (combinada com outra mudança dá `SYNC_OP_INVALID`, como o `close`):

  ```json
  {"delivery": {"action": "ASSIGN|UNASSIGN|START|WAIT", "driver_id": "...", "external_driver_name": "...", "external_driver_phone": "...", "confirm_ready": true}}
  ```

  - Autoriza pela política de `deliveryAction`.
  - Chama a mesma regra do `DeliveryAction`, sem conferir `expectedUpdatedAt`. Um DRIVER só faz START de pedido dele.
- Produces, `order_items` PATCH `{status}`:
  - para COOK, autoriza pela política de `kitchenAction` e só aceita `IN_PREPARATION` ou `READY` (outro valor dá `ROLE_FORBIDDEN`);
  - para os outros papéis, segue como hoje (`setOrderItemStatus`).
- Produces: as outras ops de COOK e DRIVER continuam recusadas pelas políticas que já existem (`ROLE_FORBIDDEN`).

- [ ] **Step 1: testes em `upload_test.go`**, no padrão do arquivo, cada um com isolamento de estabelecimento quando couber:
  - `TestUploadOrderWithDeviceItemIDs`: PUT com dois itens com ids do aparelho. O banco fica com esses ids, e um `order_items` PATCH com um deles se aplica.
  - `TestUploadOrderEditedBeforeUpload`: no mesmo lote, PUT e depois PATCH com um item novo (id novo), um removido e uma quantidade alterada. Fica tudo `applied`, e os itens do banco batem com a última lista.
  - `TestUploadOrderItemIDTaken`: um id de item de outro pedido dá `rejected` + `ORDER_ITEM_INVALID`.
  - `TestUploadDeliveryActionsInSequence`: num lote do gerente, ASSIGN (driver interno) e START `confirm_ready`. Os dois ficam `applied`, com `deliveryStartedAt` preenchido e os itens READY.
  - `TestUploadDeliveryCombinedIsInvalid`: `delivery` junto com `customer_name` dá `SYNC_OP_INVALID`.
  - `TestUploadDriverOps`:
    - o DRIVER faz START do próprio pedido: `applied`;
    - START do pedido de outro, ASSIGN e `sales` PUT: `rejected` + `ROLE_FORBIDDEN`.
  - `TestUploadCookOps`:
    - COOK com `order_items` PATCH `READY`: `applied`;
    - com `DELIVERED`: `ROLE_FORBIDDEN`;
    - com `products` PATCH: `ROLE_FORBIDDEN`.
  - `TestUploadDeliveryOnClosedOrder`: START num pedido já fechado dá `rejected` + `ORDER_NOT_DELIVERABLE`.
- [ ] **Step 2: rodar.** `go test ./internal/devicesync/ -run 'TestUpload(OrderWith|OrderEdited|OrderItemID|Delivery|Driver|Cook)'`. Esperado: FAIL.
- [ ] **Step 3: `order.ItemInput` ganha `ClientID *string`** (doc: "id of the item on the device: kept for an item of the order, used for a new item; sync only").
  - O `Create` e o `replaceItems` usam o `ClientID` como id do item novo quando ele vier.
  - No `replaceItems`, uma linha com `ClientID` que já é item do pedido conta como a linha com `ID` de hoje.
  - Conflito de PK no insert vira `ORDER_ITEM_INVALID`.
- [ ] **Step 4: ajustar `ops.go`.**
  - `orderItems()` passa o `id` da linha como `ClientID`, e não mais como `ID`.
  - `orderData` ganha `Delivery *deliveryData`.
  - `patchOrder` trata `Delivery` como trata `Close`: sozinho, e autorizado por `deliveryAction`.
  - O case `order_items PATCH` escolhe a política pelo papel e restringe os valores do COOK.
  - `mirrored` ganha `"deliveryAction"` e `"kitchenAction"`.
- [ ] **Step 5: separar a regra do `DeliveryAction`** numa função interna que recebe "checar versão: sim/não". A rota REST continua checando a versão. O sync chama `DeliveryActionFromSync(ctx, p, orderID, in DeliveryInput)` (mesmo `InTx`), sem versão.
- [ ] **Step 6: rodar os testes do Step 2.** Esperado: PASS. Depois rodar a verificação da API.
- [ ] **Step 7: atualizar a descrição do `uploadSyncOps` no `openapi.yaml` e a tabela de ops do `fase-08-sync.md`, depois commitar.**

  ```bash
  git commit -m "feat(sync): kitchen and delivery ops, device item ids on orders"
  ```

---

### Task 3: Kotlin — base das escritas: schema, mapper e recusas explicadas

**Files:**
- Modify: `kotlin/app/src/main/java/uk/tozzo/app/core/sync/LocalSchema.kt`
- Modify: `core/sync/UploadMapper.kt`, `core/sync/TozzoConnector.kt`, `core/sync/TozzoDatabase.kt` (`DatabaseRejectionSink`, `SyncRejection`, `REJECTIONS_LIST_SQL`)
- Create: `core/sync/RejectionMessages.kt`
- Create: `domain/Time.kt` (`DbTime`, definido no Task 5; criado aqui porque o mapper precisa dele) e `test/.../domain/TimeTest.kt`
- Modify: `feature/rejections/RejectionsScreen.kt`, `RejectionsViewModel.kt`
- Modify: `feature/settings/SettingsViewModel.kt`, `SettingsScreen.kt` (desvincular com recusas)
- Modify: `feature/shell/RootViewModel.kt` (`stop()` em Revoked)
- Modify: `res/values*/strings.xml`
- Test: `UploadMapperTest.kt`, `DatabaseRejectionSinkTest.kt`, `RejectionMessagesTest.kt` (novo), `RejectionsScreenTest.kt`, `SettingsViewModelTest.kt`, `RootViewModelTest.kt`, `TozzoConnectorTest.kt`

**Interfaces:**
- Consumes: o contrato de upload dos Tasks 1 e 2.
- Produces, `localSchema`:
  - `orders` ganha `driver_id`, `external_driver_name`, `external_driver_phone` (do servidor) e `items_json`, `close_json`, `delivery_json` (só do aparelho, como o `items_json` de `sales`);
  - `sync_rejections` ganha `op_data` (texto JSON com os dados da op, sem `items_json`) e `summary` (texto curto para a tela, como o nome do cliente ou do produto, gravado pelo app na hora da recusa, a partir de `op_data`).
- Produces, `UploadMapper.toJson`, regras novas:
  - `order_items` PUT e DELETE não sobem (retorna `null`, como `sale_items`).
  - `order_items` PATCH sobe com `data = {"status": …}` **só quando `quantity` não está no PATCH**. Um PATCH com `quantity` vem da edição do pedido, e o `items_json` do `orders` PATCH já leva essa mudança. Sem `status`, também não sobe.
  - **Datas:** `sold_at` e `printed_at` sobem em RFC 3339 UTC (`2026-10-20T12:00:00.000Z`), porque a API decodifica `time.Time`. O aparelho grava essas colunas no formato do sync (`YYYY-MM-DD hh:mm:ss.sss`), como o servidor manda. A conversão usa o `DbTime` deste task.
  - `orders` PUT: `items` vem do `items_json`. As colunas `is_open`, `total`, `opened_at`, `updated_at`, `seller_id`, `deleted_at`, `driver_id`, `external_driver_*` e `delivery_started_at` não sobem.
  - `orders` PATCH com `close_json`: `data = {"close": <close_json>}` e nada mais.
  - `orders` PATCH com `delivery_json`: `data = {"delivery": <delivery_json>}` e nada mais.
  - `orders` PATCH sem esses dois: `customer_name`, `is_delivery` e `delivery_address` quando presentes, mais `items` quando `items_json` estiver presente.
  - **Booleano:** coluna `is_*` com valor `1`, `1L`, `true` ou `"1"` vira `true`; com `0`, `0L`, `false` ou `"0"` vira `false`. Qualquer outro valor lança `IllegalArgumentException`, e a op vira `LOCAL_INVALID_DATA` (o `toString() != "0"` atual transforma `"false"` em `true`).
- Produces: `fun rejectionMessage(code: String?): Int` (`@StringRes`), em `RejectionMessages.kt`. É um mapa explícito dos códigos de pedido, entrega, cozinha, venda, produto, plano e sync, com texto do web quando existir, mais `LOCAL_INVALID_DATA`. Código desconhecido cai numa mensagem genérica. A linha da recusa mostra o rótulo traduzido da tabela, a mensagem, o `summary` e a data. O `detail` fica só no log (`Log.w`).
- Produces: o desvincular continua liberado com recusas, mas o diálogo diz quantas serão apagadas (plural traduzido) e pede uma confirmação a mais. O spec diz que toda recusa fica visível, e não manda guardar recusa depois de desvincular.

- [ ] **Step 1: testes que falham.**
  - `UploadMapperTest`:
    - `booleanValuesAreStrict` (`"false"` vira `false`; `"talvez"` lança);
    - `orderItemsPutIsSkipped`;
    - `ordersPutEmbedsItemsAndDropsServerColumns`;
    - `ordersPatchCarriesFullItemList`;
    - `closeGoesAlone` (um PATCH com `close_json` e `is_open = 0` vira só `{"close":{"payment_method":"PIX"}}`);
    - `deliveryGoesAlone`;
    - `orderItemQuantityPatchIsSkipped` (PATCH com `quantity` e `status` não sobe; PATCH só com `status` sobe);
    - `soldAtGoesAsRfc3339`.
  - `TimeTest`: o formato do sync e o ISO dão o mesmo `Instant`; inválido dá `null`; `format` e depois `parse` devolvem o mesmo instante.
  - `DatabaseRejectionSinkTest`: `recordsOpDataAndSummary`.
  - `RejectionMessagesTest`:
    - todo código usado nos testes de upload da API (Task 2) e em `httpx` mapeia para uma string que não é a genérica;
    - código desconhecido cai na genérica.
  - `RootViewModelTest`: `revokedStopsSync` (o `SyncController.stop()` é chamado; voltar a `Ready` chama `start()`).
  - `TozzoConnectorTest`: `uploadPaymentRequiredEmitsEvent` (o upload que recebe 402 emite `PaymentRequired`) e `uploadGoneEmitsDeleted` (410 com `ESTABLISHMENT_DELETED` emite `EstablishmentDeleted`). As duas falhas também lançam, para o lote não completar.
  - `SettingsViewModelTest`: `unbindWarnsAboutRejections`.
- [ ] **Step 2: rodar.** `./gradlew --max-workers=2 :app:testDebugUnitTest`. Esperado: FAIL nos testes novos.
- [ ] **Step 3: implementar** schema, mapper, sink (`op_data` = JSON do `data` mapeado; `summary` = `customer_name` ou `name` ou `description` do op, quando houver), mensagens, tela de recusas, aviso do desvincular, `stop()` em Revoked e os eventos de 402 e 410 no upload.
  - Strings nos 6 idiomas.
  - A migração de schema do PowerSync é automática (são views). Conferir que um banco da etapa 1 abre com o schema novo: os testes do sink criam a tabela antiga e depois a nova.
- [ ] **Step 4: rodar a verificação Kotlin** (Global Constraints). Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): order ops in the upload mapper, explained rejections, strict booleans"
  ```

---

### Task 4: Kotlin — sessão e casca: Sair, avisos de plano, COOK/DRIVER e release

**Files:**
- Modify:
  - `feature/settings/SettingsScreen.kt` e `SettingsViewModel.kt` ("Sair");
  - `feature/login/LoginViewModel.kt` e `LoginScreen.kt`;
  - `core/session/SessionRepository.kt`;
  - `feature/firstsync/FirstSyncScreen.kt` e `FirstSyncViewModel.kt`;
  - `feature/shell/ShellScreen.kt`, `AppDrawer.kt` e `RootViewModel.kt`;
  - `ui/components/TozzoButton.kt` e `ConfirmDialog.kt`;
  - `AndroidManifest.xml`;
  - `app/proguard-rules.pro`;
  - `.github/workflows/android-kotlin.yml`;
  - `res/values*/strings.xml`.
- Create: `res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml`, `ui/icons/TozzoIcons.kt` (vetores Lucide dos módulos)
- Test: `SettingsViewModelTest`, `SettingsScreenTest`, `LoginViewModelTest`, `SessionRepositoryTest`, `FirstSyncViewModelTest` (novo), `ShellScreenTest`, `RootViewModelTest`

**Interfaces:**
- Consumes: `SessionRepository.signOutKeepingData()` (já existe).
- Produces:
  - **"Sair"** em Configurações: chama `signOutKeepingData()`, `SyncController.stop()` e leva ao login, mantendo o vínculo e o banco. Só o mesmo usuário entra de novo. Fica sempre liberado.
  - **`OtherUserBound`:** a mensagem diz quem está vinculado (`userName` do binding) e que essa pessoa precisa usar "Desvincular este aparelho" em Configurações.
  - **`LoginResult.DeviceLimitReached`:** vira um `Notice` com a mensagem, o limite e o botão do plano no web (`WebLinks`, rota de plano do site).
  - **402 no `POST /v1/devices`:** vira `LoginResult.PaymentRequired`, um `Notice` com o link para o site.
  - A senha não leva `trim()`; só o email.
  - **FirstSync:**
    - com `downloadFailed` por mais de 20 s, ou 30 s sem progresso estando online, mostra a mensagem de erro e o botão "Sair" (o mesmo do item acima);
    - offline, mostra "Conecte-se à internet para baixar os dados".
  - **COOK e DRIVER sem gaveta:** o shell desses papéis não tem gaveta nem ☰. O topo mostra o título do módulo, o selo de sync e um menu ⋮ com "Configurações" e "Sair".
  - **Ícones da gaveta:** os mesmos desenhos Lucide do web (`front-tozzo.uk/src/layouts/DashboardLayout.tsx` ou onde os ícones da navegação estiverem), como `ImageVector`, um por `AppDestination`.
  - **Componentes:**
    - `TozzoButton` sem elevação em todas as variantes;
    - o "Cancelar" do `ConfirmDialog` usa `R.string.common_cancel` do app, e não `android.R.string.cancel`.
  - **Backup:**
    - `android:dataExtractionRules="@xml/data_extraction_rules"` excluindo tudo em `<cloud-backup>` e `<device-transfer>`;
    - `android:fullBackupContent="@xml/backup_rules"` excluindo tudo.
  - **CI:**
    - `:app:assembleRelease` no workflow, e `permissions: contents: read` e `concurrency` por ref;
    - `proguard-rules.pro` com as regras que o release precisar para Hilt, kotlinx.serialization (modelos `@Serializable`), Tink e PowerSync.

- [ ] **Step 1: testes que falham.**
  - `SettingsViewModelTest.signOutKeepsBindingAndData`.
  - `LoginViewModelTest`: `otherUserMessageNamesBoundUser`, `passwordIsNotTrimmed`, `deviceLimitOpensNotice`.
  - `SessionRepositoryTest.registerPaymentRequiredIsNotice`.
  - `FirstSyncViewModelTest`: `showsErrorAfterTimeout` (com `TestScope` e tempo virtual), `offlineShowsConnectMessage`.
  - `ShellScreenTest`:
    - `cookHasNoDrawer` (COOK não tem o botão de abrir menu e tem o menu ⋮ com Sair);
    - `drawerItemsHaveIcons`.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas.
- [ ] **Step 4: smoke do release.**
  - Rodar `:app:assembleRelease`. Para o smoke local, assinar com a chave de debug; a chave do EAS só entra na etapa 6.
  - Instalar no emulador e conferir que abre, que o login e o primeiro sync funcionam e que o selo muda.
  - Registrar no relatório o tamanho do APK e as regras ProGuard que precisou.
  - Se o emulador não estiver de pé, subir com o comando da memória do projeto.
- [ ] **Step 5: rodar a verificação Kotlin (com `assembleRelease`).** Esperado: PASS.
- [ ] **Step 6: commitar.**

  ```bash
  git commit -m "feat(kotlin): sign out, plan notices, cook and driver shell, release build"
  ```

---

### Task 5: Kotlin — base de domínio, `LocalSql` e seletor de produtos

**Files:**
- Create:
  - `domain/Money.kt`;
  - `domain/Food.kt` (enums e modelos de leitura).
  - `domain/Time.kt` já existe (Task 3): reusar, sem duplicar.
- Create:
  - `core/data/LocalSql.kt` (interface e implementação PowerSync);
  - `core/data/DataModule.kt` (Hilt);
  - `core/data/CatalogRepository.kt` (leitura).
- Create: `ui/components/ProductPicker.kt`, `ui/components/MoneyText.kt`, `ui/components/PaymentMethodSelector.kt`, `ui/components/TypeChip.kt`
- Create (teste):
  - `test/.../testing/RobolectricSql.kt`: implementação de `LocalSql` sobre o `SQLiteDatabase` do Robolectric, com uma tabela por `Table` do `localSchema`: `id TEXT PRIMARY KEY` mais as colunas;
  - `MoneyTest.kt`, `CatalogRepositoryTest.kt`, `ProductPickerTest.kt`.
- Modify: `res/values*/strings.xml`

**Interfaces:**
- Produces:

```kotlin
object Money {
    /** "12.5" -> 1250; null, blank or not a decimal -> null. Never Double. */
    fun parseDecimalToCents(raw: String?): Long?
    /** 1250 -> "12.50" (what the sync sends as numeric text). */
    fun centsToDecimal(cents: Long): String
    /** Digits typed into a price field, as cents ("1250" -> 1250), like lib/money.ts of the web. */
    fun centsFromInput(typed: String): Long
    fun format(cents: Long, locale: Locale): String // BRL
}

enum class PaymentMethod { CASH, PIX, CREDIT_CARD, DEBIT_CARD, ON_ACCOUNT }   // order of the selector
enum class ItemStatus { IN_PREPARATION, READY, DELIVERED; companion object { fun parse(raw: String?): ItemStatus } } // REQUESTED and unknown -> IN_PREPARATION
enum class KitchenStage { IN_PREPARATION, READY }   // IN_PREPARATION with kitchen_ready_at counts as READY (kitchenStage of the API)

object DbTime {
    /** "YYYY-MM-DD hh:mm:ss.sss" in UTC (the sync format) or ISO-8601 -> Instant; invalid -> null. */
    fun parse(raw: String?): Instant?
    /** Instant -> the sync format, for columns the device writes. */
    fun format(at: Instant): String
}

interface LocalSql {
    suspend fun execute(sql: String, params: List<Any?> = emptyList())
    suspend fun <T> getAll(sql: String, params: List<Any?> = emptyList(), map: (SqlRow) -> T): List<T>
    fun <T> watch(sql: String, params: List<Any?> = emptyList(), map: (SqlRow) -> T): Flow<List<T>>
    /** All [block]'s writes commit together or not at all. */
    suspend fun <T> writeTransaction(block: suspend (SqlTx) -> T): T
}
interface SqlRow { fun string(column: String): String?; fun long(column: String): Long? }
interface SqlTx { suspend fun execute(sql: String, params: List<Any?> = emptyList()) }

data class ProductType(val id: String, val description: String, val color: String?, val isActive: Boolean)
data class Product(val id: String, val name: String, val priceCents: Long, val ingredients: String?,
                   val typeId: String?, val imageKey: String?)

class CatalogRepository @Inject constructor(private val sql: LocalSql) {
    /** Live types, by description; [includeInactive] for the Products screen. */
    fun types(includeInactive: Boolean): Flow<List<ProductType>>
    /** Live products, by name, whose type is active or absent; [search] matches the name, ignoring case. */
    fun products(search: String, typeId: String?, limit: Int): Flow<List<Product>>
    fun product(id: String): Flow<Product?>
}

@Composable fun ProductPicker(
    types: List<ProductType>, products: List<Product>, search: String, typeId: String?,
    onSearch: (String) -> Unit, onType: (String?) -> Unit, onAdd: (Product) -> Unit, modifier: Modifier = Modifier,
)
```

- Regras:
  - linhas com `deleted_at` não nulo nunca aparecem;
  - produto com preço inválido (`null` em `Money`) não aparece no seletor;
  - a busca do `ProductPicker` tem debounce de 300 ms no ViewModel de quem usa, não no composable;
  - o rótulo de tipo traduz os códigos conhecidos como o `getCatalogLabel` do web (`front-tozzo.uk/src/i18n/labels.ts`): BURGER, PIZZA, DRINK(S), FRIES, DESSERT(S), SIDE(S), HOT_DOG, EXTRA, OTHER; senão usa `description`.
- A implementação PowerSync do `LocalSql` usa `PowerSyncDatabase.execute`, `getAll`, `watch` e `writeTransaction` do `TozzoDatabase.database()`, sempre em `Dispatchers.IO`.

- [ ] **Step 1: testes que falham.**
  - `MoneyTest`:
    - `"12.5"` → 1250; `"12.50"` → 1250; `"0"` → 0; `"1234567.89"` → 123456789;
    - `null`, `""` e `"abc"` → `null`;
    - `"12.345"` → `null` (mais de 2 casas é dado inválido);
    - `centsToDecimal(5)` = `"0.05"`;
    - `centsFromInput("12a50")` = 1250;
    - `format(1250, Locale("pt","BR"))` = `"R$ 12,50"`, com o espaço que o `NumberFormat` usar; o teste compara com `NumberFormat`.
  - `CatalogRepositoryTest` (Robolectric):
    - tipo inativo esconde os produtos dele em `products`;
    - `deleted_at` esconde;
    - a busca ignora maiúsculas;
    - `limit` vale;
    - `types(includeInactive = false)` omite inativos.
  - `ProductPickerTest`: tocar num produto chama `onAdd`; o chip "Todas" limpa o tipo.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): money, local sql seam, catalog reads and product picker"
  ```

---

### Task 6: Kotlin — Produtos e tipos

Conteúdo e regras: `spec-web-comida.md` §6.

**Files:**
- Create: `feature/products/ProductsScreen.kt`, `ProductsViewModel.kt`, `ProductFormScreen.kt`, `ProductTypeFormScreen.kt`
- Create: `core/data/CatalogWriter.kt`, `core/network/UploadsApi.kt`, `core/data/ProductImageUploader.kt`
- Modify: `core/data/CatalogRepository.kt`, `feature/shell/ShellScreen.kt` (rota PRODUCTS), `NetworkModule.kt`, `gradle/libs.versions.toml`, `app/build.gradle.kts` (Coil 3), `res/values*/strings.xml`
- Test: `CatalogWriterTest.kt`, `ProductsViewModelTest.kt`, `ProductsScreenTest.kt`, `ProductImageUploaderTest.kt` (MockWebServer)

**Interfaces:**
- Consumes: `LocalSql`, `CatalogRepository`, `Money`, `TypeChip` (Task 5).
- Produces, escritas locais que viram ops que o servidor já aceita:

```kotlin
class CatalogWriter @Inject constructor(private val sql: LocalSql) {
    suspend fun createProduct(name: String, priceCents: Long, ingredients: String, typeId: String?): String // id
    suspend fun updateProduct(id: String, name: String, priceCents: Long, ingredients: String, typeId: String?)
    suspend fun deleteProduct(id: String)
    suspend fun createType(description: String, color: String): String
    suspend fun updateType(id: String, description: String, color: String)
    suspend fun deleteType(id: String)
}
```

- O preço vai para a coluna `price` como `Money.centsToDecimal`.
- O mapper precisa mandar `price_cents` (Long) e não `price`. Acrescentar essa tradução no `UploadMapper`, com teste: em `products`, `price` (texto decimal) vira `price_cents`.
- `ProductImageUploader.upload(productId, uri)` é só online:
  1. `POST /v1/uploads` com `{kind:"product", targetId, contentType, sizeBytes}`;
  2. `PUT` no `uploadUrl` com os `headers` devolvidos (sem `content-length` e `host`) e `Content-Type`;
  3. `PATCH /v1/products/{id}` com `{imageKey}`.

  Aceita JPEG, PNG ou WebP de até 5 MiB, conferido antes de enviar. O arquivo vem do Photo Picker do Android (`PickVisualMedia`), sem permissão. O PUT pré-assinado usa um `OkHttpClient` sem o `AuthInterceptor`.
- A URL da imagem segue a regra de `api-tozzo.uk/internal/platform/storage/media.go` (`Media.URL`). A base pública de mídia da dev vira `buildConfigField("String", "MEDIA_BASE_URL", …)`, nunca fixa no código. O Coil mostra a miniatura no formulário e na lista.
- A tela tem duas abas, Produtos e Tipos:
  - **Produtos:** busca, chip do tipo e preço. Lista com `LIMIT` crescente (rolagem infinita de 50 em 50).
  - **Tipos:** inclui inativos esmaecidos com "(inativo)".
  - Botão "Novo" conforme a aba. Editar e excluir com confirmação; o texto da exclusão de tipo avisa que os produtos do tipo também saem.
  - Upload de imagem desligado offline, com o motivo.
- Formulário de produto:
  - Nome obrigatório;
  - Preço com máscara de centavos, de 0 a 9999999999;
  - Tipo ("Sem tipo" ou um tipo, inclusive inativo);
  - Ingredientes.
- Formulário de tipo:
  - Descrição obrigatória;
  - Cor escolhida numa paleta fixa de 12 cores (decisão do agente: sem seletor livre no celular). A paleta inclui `#9E9E9E` e as cores de estado do Global Constraints.

- [ ] **Step 1: testes que falham.**
  - `CatalogWriterTest`:
    - criar grava a linha com o preço decimal;
    - excluir marca para DELETE;
    - excluir tipo não mexe nos produtos localmente (o servidor decide).
  - `UploadMapperTest.productPriceGoesAsCents`.
  - `ProductImageUploaderTest`:
    - os 3 passos na ordem, com os headers;
    - arquivo de 6 MiB é recusado sem request;
    - 503 `NOT_READY` vira o erro próprio.
  - `ProductsViewModelTest`: nome vazio ou preço vazio bloqueia o salvar.
  - `ProductsScreenTest`:
    - as abas trocam o botão "Novo";
    - o tipo inativo aparece com "(inativo)".
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas, com os textos do web.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): products and product types, offline, with image upload"
  ```

---

### Task 7: Kotlin — Vender

Tela de balcão: o fluxo do `inventario-rn.md` §4 e §5, sem o adicional e com as regras do web.

**Files:**
- Create: `feature/sell/SellScreen.kt`, `SellViewModel.kt`, `CartSheet.kt`
- Create: `core/data/SaleWriter.kt`, `core/data/OrderWriter.kt` (só `createOrder` neste task; o Task 8 completa)
- Modify: `feature/shell/ShellScreen.kt` (rota SELL), `res/values*/strings.xml`
- Test: `SaleWriterTest.kt`, `OrderWriterTest.kt`, `SellViewModelTest.kt`, `SellScreenTest.kt`

**Interfaces:**
- Consumes: `ProductPicker`, `CatalogRepository`, `Money`, `PaymentMethodSelector`, `LocalSql` (Task 5); o mapper de `orders` e `sales` (Task 3).
- Produces:

```kotlin
data class CartLine(val productId: String, val name: String, val unitPriceCents: Long, val quantity: Int)

class SaleWriter @Inject constructor(private val sql: LocalSql, private val binding: DeviceBinding, private val clock: Clock) {
    /** One transaction: the sales row (total, sold_at now, customer_name, payment_method, seller_id, items_json) and its sale_items rows. */
    suspend fun createSale(lines: List<CartLine>, customerName: String?, payment: PaymentMethod?): String
    suspend fun cancelSale(id: String) // used by Task 11: is_cancelled = 1
}

class OrderWriter @Inject constructor(private val sql: LocalSql, private val binding: DeviceBinding, private val clock: Clock) {
    /** One transaction: the orders row (is_open 1, opened_at/updated_at now, total, seller_id, items_json with device item ids) and its order_items rows (status IN_PREPARATION). */
    suspend fun createOrder(lines: List<CartLine>, customerName: String?, isDelivery: Boolean, deliveryAddress: String?): String
}
```

- **Linhas do `items_json`:**
  - de venda: `{"product_id","quantity","unit_price_cents"}`, como o `saleLine` da API;
  - de pedido: `{"id","product_id","quantity"}`, com o id do aparelho (Task 2).
- **Carrinho:** fica no `SellViewModel`, num `SavedStateHandle` (sobrevive à morte do processo).
  - Tocar no mesmo produto soma 1. Quantidade mínima 1; o "−" em 1 vira lixeira. Máximo 10000.
  - "Ver conta (N)" fixo embaixo, com N = soma das quantidades. Some com o carrinho vazio.
- **Folha da conta (`CartSheet`):**
  - campo Cliente/Mesa;
  - "Pedido para entrega", com endereço obrigatório de até 500 caracteres, só para quem vê o módulo ORDERS;
  - linhas com − e +;
  - total;
  - seletor de pagamento ("Não informado" + 5);
  - botões "Gerar pedido" (só se o módulo ORDERS estiver visível), "Venda direta" e "Limpar" (com confirmação).
  - Total 0 ou carrinho vazio desliga os botões.
- **Depois de gerar:** limpa o carrinho, fecha a folha e mostra um snackbar "Venda registrada" ou "Pedido criado".
  - O snackbar da venda tem a ação "Ver venda", que abre o detalhe do Task 11. Até lá, a ação não aparece.
  - A impressão é da etapa 6.
- **Lista do catálogo:** `ProductPicker` em tela cheia, só com tipos ativos.

- [ ] **Step 1: testes que falham.**
  - `SaleWriterTest`:
    - a transação grava `sales` e `sale_items`;
    - o `items_json` tem os centavos;
    - o `total` é a soma decimal certa (`"25.00"` para 2 × 12,50);
    - `seller_id` = usuário vinculado.
  - `OrderWriterTest`:
    - os ids dos `order_items` são os do `items_json`;
    - pedido de entrega sem endereço lança `IllegalArgumentException`.
  - `SellViewModelTest`:
    - mesmo produto soma;
    - `−` em 1 remove;
    - o carrinho sobrevive a um `SavedStateHandle` recriado;
    - "Gerar pedido" fica escondido sem o módulo ORDERS.
  - `SellScreenTest`: "Ver conta" mostra o total de itens.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): sell screen with cart, direct sale and new order"
  ```

---

### Task 8: Kotlin — Pedidos

Conteúdo e regras: `spec-web-comida.md` §1 e §3.

**Files:**
- Create: `feature/orders/OrdersScreen.kt`, `OrdersViewModel.kt`, `OrderEditScreen.kt`, `OrderEditViewModel.kt`
- Create: `core/data/OrderRepository.kt`
- Modify: `core/data/OrderWriter.kt`, `feature/shell/ShellScreen.kt` (rota ORDERS e rota de edição), `res/values*/strings.xml`
- Test: `OrderRepositoryTest.kt`, `OrderWriterTest.kt`, `OrderEditViewModelTest.kt`, `OrdersScreenTest.kt`

**Interfaces:**
- Consumes: `OrderWriter.createOrder` (Task 7), `ProductPicker` e `PaymentMethodSelector` (Task 5).
- Produces:

```kotlin
data class OrderItemView(val id: String, val productId: String, val productName: String?, val quantity: Int,
                         val unitPriceCents: Long, val status: ItemStatus)
data class OrderView(val id: String, val customerName: String?, val isDelivery: Boolean, val deliveryAddress: String?,
                     val delivering: Boolean, val openedAt: Instant?, val updatedAt: Instant?, val totalCents: Long,
                     val sellerName: String?, val driverId: String?, val externalDriverName: String?,
                     val externalDriverPhone: String?, val items: List<OrderItemView>)
data class OrderFilter(val customer: String = "", val seller: String = "", val minCents: Long? = null, val maxCents: Long? = null)

class OrderRepository @Inject constructor(private val sql: LocalSql) {
    /** Open, not deleted, newest updated first; items not deleted. */
    fun openOrders(filter: OrderFilter): Flow<List<OrderView>>
    fun order(id: String): Flow<OrderView?>
}

// OrderWriter, added:
suspend fun updateOrder(id: String, customerName: String?, isDelivery: Boolean, deliveryAddress: String?, lines: List<EditLine>)
suspend fun setItemStatus(itemId: String, status: ItemStatus)
suspend fun closeOrder(id: String, payment: PaymentMethod?)   // is_open 0 + close_json
suspend fun deleteOrder(id: String)
data class EditLine(val id: String, val productId: String, val name: String, val unitPriceCents: Long, val quantity: Int)
```

- `updateOrder` regrava numa transação:
  - `items_json` com a lista completa: as linhas existentes mantêm o `id`, e as novas levam UUID novo;
  - insere, atualiza ou apaga as linhas de `order_items`. Item cuja quantidade mudou volta a `IN_PREPARATION`, como no servidor;
  - recalcula o `total`.
- `delivering` = `delivery_started_at` não nulo. Pedido entregando não se edita, não se apaga nem troca status de item; os botões ficam desligados com o motivo.
- O total da lista e da edição é a soma `unit_price × quantidade` dos itens locais. Um item sem preço legível conta 0 e mostra "—".
- **Lista:**
  - filtros (Cliente/Mesa, Criado por, mínimo e máximo), aplicados só ao tocar "Buscar";
  - linha com cliente (ou "Não informado"), a linha de entrega (`Pedido para entrega: {endereço}` ou `Entregando: {endereço}`), o resumo "2x X, 1x Y", quem criou, data/hora e total;
  - botão "Novo pedido", que abre a tela Vender com o carrinho vazio.
- **Edição em tela cheia:**
  - cliente, entrega com endereço, itens (−, +, lixeira) e o seletor de status por item, que grava na hora com `setItemStatus`;
  - "Adicionar item" (`ProductPicker` numa folha);
  - "Salvar";
  - fechar: só se não for entrega, com o seletor de pagamento e a confirmação do web;
  - excluir, com confirmação.
  - Salvar com 0 itens é permitido; fechar com 0 itens fica desligado.
- Uma recusa do servidor para esse pedido aparece na lista de recusas (Task 3). A tela de edição mostra um aviso se o pedido sumir ou fechar enquanto aberta: o `Flow` emite `null` ou `is_open = 0`, e a tela mostra "Este pedido já foi fechado." e volta.

- [ ] **Step 1: testes que falham.**
  - `OrderRepositoryTest`:
    - pedido fechado e apagado não aparecem;
    - os filtros de cliente, vendedor (pelo `users.name`), mínimo e máximo funcionam;
    - `delivering` sai de `delivery_started_at`.
  - `OrderWriterTest`:
    - `updateOrderKeepsIdsAndAddsNew`;
    - `quantityChangeResetsStatus`;
    - `closeWritesCloseJsonOnly` (o `close_json` é `{"payment_method":"PIX"}`, ou `{}` sem pagamento);
    - `setItemStatusWritesStatus`.
  - `OrderEditViewModelTest`:
    - entregando bloqueia salvar, excluir e status;
    - pedido de entrega não mostra o fechar;
    - fechado no servidor (o `Flow` emite `is_open = 0`) emite o evento de sair.
  - `OrdersScreenTest`: os filtros só valem depois de "Buscar".
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas, com os textos do web.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): open orders list and order editing, offline"
  ```

---

### Task 9: Kotlin — Cozinha

Conteúdo e regras: `spec-web-comida.md` §4. Funciona igual para COOK (entrada direta, sem gaveta) e para a equipe.

**Files:**
- Create: `feature/kitchen/KitchenScreen.kt`, `KitchenViewModel.kt`
- Create: `core/data/KitchenRepository.kt`
- Modify: `feature/shell/ShellScreen.kt` (rota KITCHEN), `res/values*/strings.xml`
- Test: `KitchenRepositoryTest.kt`, `KitchenViewModelTest.kt`, `KitchenScreenTest.kt`

**Interfaces:**
- Consumes: `OrderWriter.setItemStatus` (Task 8), `LocalSql`, `KitchenStage` (Task 5).
- Produces:

```kotlin
data class KitchenCard(val orderId: String, val customerName: String?, val openedAt: Instant?, val productId: String,
                       val productName: String?, val quantity: Int, val stage: KitchenStage, val itemIds: List<String>)

class KitchenRepository @Inject constructor(private val sql: LocalSql) {
    /** Open orders not out for delivery, oldest first; items IN_PREPARATION/REQUESTED or READY merged per order + product + stage (DELIVERED left out). */
    fun board(): Flow<Map<KitchenStage, List<KitchenCard>>>
}
```

- **Mover um cartão:** chama `setItemStatus(itemId, READY)`, ou `IN_PREPARATION`, para cada id do cartão, numa só transação (acrescentar `setItemsStatus(ids, status)` ao `OrderWriter`).
  - O cartão muda de aba na hora, porque o banco local muda.
  - A recusa do servidor vai para a lista de recusas.
- **Tela:**
  - abas "Em preparo (N)" e "Pronto (N)";
  - cartão "Nx Produto" (ou "Produto indisponível"), com o cliente ou "Pedido {6 primeiros caracteres}";
  - botão "Marcar pronto" ou "Voltar para preparo";
  - toque longo ou ⓘ abre as informações do pedido (cliente, id, feito em, item, estado).
- Lista rolável, sem paginação: o banco local já limita aos pedidos abertos.

- [ ] **Step 1: testes que falham.**
  - `KitchenRepositoryTest`:
    - itens do mesmo produto e estágio no mesmo pedido se fundem, somando a quantidade e juntando os ids;
    - `REQUESTED` conta como IN_PREPARATION, e IN_PREPARATION com `kitchen_ready_at` conta como READY;
    - pedido entregando, fechado ou apagado não aparece;
    - item DELIVERED não aparece;
    - ordem por `opened_at`.
  - `KitchenViewModelTest.moveWritesEveryItemOfTheCard`.
  - `KitchenScreenTest`: o contador da aba e "Marcar pronto" chamam o ViewModel.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): kitchen board, offline"
  ```

---

### Task 10: Kotlin — Entregas

Conteúdo e regras: `spec-web-comida.md` §5. O DRIVER entra direto, sem gaveta.

**Files:**
- Create: `feature/deliveries/DeliveriesScreen.kt`, `DeliveriesViewModel.kt`, `AssignDriverSheet.kt`
- Create: `core/data/DeliveryRepository.kt`
- Modify: `core/data/OrderWriter.kt`, `feature/shell/ShellScreen.kt` (rota DELIVERIES), `res/values*/strings.xml`
- Test: `DeliveryRepositoryTest.kt`, `OrderWriterTest.kt`, `DeliveriesViewModelTest.kt`, `DeliveriesScreenTest.kt`

**Interfaces:**
- Consumes: `OrderRepository`/`OrderView` (Task 8), `OrderWriter.closeOrder` (Task 8), `PaymentMethodSelector`.
- Produces:

```kotlin
data class Driver(val id: String, val name: String, val available: Boolean)

class DeliveryRepository @Inject constructor(private val sql: LocalSql) {
    /** Open delivery orders, oldest first, split by delivery_started_at (WAITING / DELIVERING). */
    fun board(): Flow<Map<DeliveryStage, List<OrderView>>>
    /** users with role DRIVER, by name; available = no open order of theirs with delivery_started_at. */
    fun drivers(): Flow<List<Driver>>
}
enum class DeliveryStage { WAITING, DELIVERING }

// OrderWriter, added (each writes delivery_json and the visible columns, in one transaction):
suspend fun assignDriver(orderId: String, driverId: String)
suspend fun assignExternal(orderId: String, name: String, phone: String?)
suspend fun unassign(orderId: String)
suspend fun startDelivery(orderId: String, confirmReady: Boolean)   // delivery_started_at now; items untouched locally (the server marks them READY, and the download brings it: an order_items PATCH from a DRIVER would be refused)
suspend fun waitDelivery(orderId: String)                            // delivery_started_at null
```

- **O `delivery_json` de cada ação:**
  - ASSIGN interno: `{"action":"ASSIGN","driver_id":"…"}`;
  - ASSIGN externo: `{"action":"ASSIGN","external_driver_name":"…","external_driver_phone":"…"}`, com nome obrigatório de até 120 caracteres e telefone opcional de até 40;
  - UNASSIGN: `{"action":"UNASSIGN"}`;
  - START: `{"action":"START","confirm_ready":true}`, ou sem o campo;
  - WAIT: `{"action":"WAIT"}`.
- **Regras locais, iguais às do servidor, para não gerar recusa evitável:**
  - ASSIGN e UNASSIGN só antes de sair;
  - START precisa de ao menos 1 item. Com itens que não estão READY ou DELIVERED, abre o diálogo "Itens ainda não estão prontos", com a lista e o botão "Confirmar e sair para entrega";
  - WAIT só entregando;
  - entregador interno só se `available`.
- **"Finalizar entrega"** (coluna Entregando): diálogo com o seletor de pagamento, que chama `closeOrder`.
- **DRIVER:** vê só "Saiu para entrega" (START) e "Ver pedido". Não vê atribuir, voltar, finalizar nem a lista de entregadores. O sync já só traz os pedidos dele.
- **Tela:**
  - abas "Aguardando (N)" e "Entregando (N)";
  - cartão com cliente (ou "Pedido {6 caracteres}"), endereço, "data · total", "Entregador: {nome} · {telefone}" e até 3 itens "Nx Nome · Pronto|Em preparo", mais "…";
  - "Ver pedido" abre a edição do Task 8 em somente leitura. Acrescentar o parâmetro `readOnly` à rota de edição.

- [ ] **Step 1: testes que falham.**
  - `DeliveryRepositoryTest`:
    - só pedidos de entrega abertos;
    - a divisão por `delivery_started_at`;
    - o entregador fica indisponível com um pedido entregando.
  - `OrderWriterTest`:
    - `assignWritesDeliveryJsonAndDriverColumn`;
    - `startWithConfirmLeavesItemsAlone` (só `orders` muda; nenhuma escrita em `order_items`);
    - `externalNameRequired`.
  - `DeliveriesViewModelTest`:
    - o START com item pendente pede confirmação;
    - DRIVER não tem ações de gestão;
    - entregador ocupado não pode ser escolhido.
  - `DeliveriesScreenTest`: o cartão mostra o entregador externo com telefone.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas, com os textos do web.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): deliveries board with driver actions, offline"
  ```

---

### Task 11: Kotlin — Vendas

Conteúdo e regras: `spec-web-comida.md` §2. Os filtros do app antigo (`inventario-rn.md` §8) valem quando o web também os tem.

**Files:**
- Create: `feature/sales/SalesScreen.kt`, `SalesViewModel.kt`, `SaleDetailScreen.kt`, `SalesFilterSheet.kt`
- Create: `core/data/SaleRepository.kt`
- Modify: `feature/shell/ShellScreen.kt` (rotas SALES e detalhe), `feature/sell/SellScreen.kt` (a ação "Ver venda" do snackbar), `res/values*/strings.xml`
- Test: `SaleRepositoryTest.kt`, `SalesViewModelTest.kt`, `SalesScreenTest.kt`

**Interfaces:**
- Consumes: `SaleWriter.cancelSale` (Task 7), `Money`, `DbTime`, `PaymentMethod`.
- Produces:

```kotlin
data class SaleFilter(val from: Instant, val to: Instant?, val customer: String = "", val seller: String = "",
                      val minCents: Long? = null, val maxCents: Long? = null)
data class SaleLineView(val productName: String?, val quantity: Int, val unitPriceCents: Long)
data class SaleView(val id: String, val soldAt: Instant?, val customerName: String?, val sellerName: String?,
                    val payment: PaymentMethod?, val totalCents: Long, val isCancelled: Boolean, val lines: List<SaleLineView>)
data class SalesSummary(val count: Int, val totalCents: Long)

class SaleRepository @Inject constructor(private val sql: LocalSql) {
    /** Not cancelled, sold_at in [from, to], newest first, at most [limit] rows. */
    fun sales(filter: SaleFilter, limit: Int): Flow<List<SaleView>>
    /** Count and sum of every sale of the filter, not only the loaded ones. */
    fun summary(filter: SaleFilter): Flow<SalesSummary>
    fun sale(id: String): Flow<SaleView?>
}
```

- **Linhas da venda:**
  - vêm de `sale_items`, com o preço `unit_price` da própria venda e nunca o preço atual do produto (bug do app antigo);
  - uma venda local ainda não sincronizada mostra as linhas que o `SaleWriter` gravou em `sale_items`.
- **O filtro de data compara instantes.** `sold_at` está em UTC no formato do sync, então a consulta usa `julianday`/`datetime` do SQLite sobre o texto, ou compara o texto normalizado; nunca a data local como texto.
  - Padrão: início = agora − 24 h; fim = sem limite até o usuário mexer.
- **Tela:**
  - cabeçalho "Fechamento do período" (soma, em verde), "Total de registros: N" e o botão Filtros (data e hora de início e fim, Cliente/Mesa, Criado por, mínimo e máximo, com "Aplicar" e "Limpar");
  - linhas agrupadas por dia: cliente (ou "Não informado"), resumo dos itens, quem vendeu, hora, pagamento (ou "Não informado") e total;
  - rolagem infinita, 50 por vez (`limit` += 50);
  - FAB "Nova venda" abre Vender.
- **Detalhe da venda:**
  - cliente, data/hora, vendedor, pagamento, itens ("N unidades" × preço e subtotal) e total;
  - "Cancelar venda", com a confirmação do web, chama `cancelSale` e volta;
  - venda cancelada some da lista, como no web.

- [ ] **Step 1: testes que falham.**
  - `SaleRepositoryTest`:
    - cancelada não aparece;
    - o filtro de período usa instantes (uma venda às 23:30 UTC aparece no dia certo);
    - `summary` conta todas, não só o `limit`;
    - a linha usa o `unit_price` da venda mesmo com o produto mais caro hoje;
    - os filtros de cliente, vendedor e valor funcionam.
  - `SalesViewModelTest`:
    - mudar o filtro volta o `limit` para 50;
    - "Carregar mais" soma 50.
  - `SalesScreenTest`: o fechamento mostra a soma formatada.
- [ ] **Step 2: rodar.** Esperado: FAIL.
- [ ] **Step 3: implementar.** Strings nos 6 idiomas, com os textos do web.
- [ ] **Step 4: rodar a verificação Kotlin.** Esperado: PASS.
- [ ] **Step 5: commitar.**

  ```bash
  git commit -m "feat(kotlin): sales history with period summary, detail and cancel"
  ```

---

### Task 12: Publicar na dev e validar no emulador

Este task tem efeitos fora do repo: push na `dev` (que publica), restart do PowerSync na VM de dev e contas de teste na dev. O usuário autorizou em 2026-10-20 ("vai fazendo"), e a criação das contas foi escolha dele. **Produção (`main`) intocada.**

- [ ] **Step 1: API.** `git push origin dev` em `api-tozzo.uk`. Acompanhar o workflow "Go API" (`gh run watch`) até test e deploy passarem. Se o registry der "Data limit exceeded" de novo, rodar só o job que falhou.
- [ ] **Step 2: PowerSync na VM.** O deploy do Go não reinicia o PowerSync. Por SSH (comando do `AGENTS.md` da raiz):
  - conferir que `/home/victor/dev-app/backend-api/deploy/powersync/sync-rules.yaml` está na versão nova;
  - ver em `/home/victor/dev-app/compose*.y*ml` como o PowerSync monta a config;
  - `docker compose restart powersync` (o nome do serviço está no compose);
  - `docker logs --since 2m dev-app-powersync-1`, sem erro de regras.
  Se as regras estiverem num caminho que o `git pull` não atualiza, relatar e copiar o arquivo para onde o compose espera, sem mexer em segredos.
- [ ] **Step 3: contas de teste.** Com o gerente de teste (credenciais só na linha de comando, nunca em arquivo ou log), criar pela `POST /v1/users` (ver o contrato em `api/openapi.yaml`) "Teste Cozinha" (COOK) e "Teste Entregador" (DRIVER) no estabelecimento de teste.
  - A senha é gerada na hora e passada só ao usuário no relatório final.
  - Se o plano do estabelecimento não permitir mais usuários, parar e perguntar ao usuário.
- [ ] **Step 4: roteiro no emulador.** Build debug instalado; emulador com memória limitada. Cada item com resultado registrado:
  1. **Gerente:**
     - Vender → venda direta com PIX, que aparece em Vendas com o pagamento;
     - Vender → pedido com 2 itens, que aparece em Pedidos e na Cozinha.
  2. **Offline (`svc wifi disable` e `svc data disable`):**
     - criar pedido, editar (item novo, quantidade alterada), mandar um item para Pronto na Cozinha e criar uma venda;
     - religar a rede: tudo sobe sem recusa, e os ids de itens no servidor (`GET /v1/orders/{id}`) são os do aparelho.
  3. **Entrega:**
     - pedido para entrega, ASSIGN ao "Teste Entregador" e START com confirmação, ainda offline;
     - religar a rede: as duas ações se aplicam;
     - Finalizar com dinheiro: o pedido vira venda.
  4. **Conflito:** fechar no web um pedido aberto no app e editá-lo offline no app; ao religar a rede, a recusa aparece explicada na lista.
  5. **Produtos:**
     - criar tipo e produto offline, que aparecem no Vender e sobem;
     - online, trocar a imagem de um produto.
  6. **COOK:**
     - desvincular o gerente (fila vazia) e entrar como "Teste Cozinha": sem gaveta, Cozinha direto;
     - no banco local (`run-as` + Python, como na etapa 1), `sales` está vazia;
     - marcar pronto sobe.
  7. **DRIVER:**
     - desvincular e entrar como "Teste Entregador": só os pedidos atribuídos a ele;
     - START de um pedido dele se aplica.
  8. **Release:** `assembleRelease` assinado com a chave de debug, instalado, com login e uma venda.
- [ ] **Step 5: medidas.** No build release: abertura a frio (mediana de 5 `am start -W`), PSS em uso (`dumpsys meminfo`) e tamanho do APK release. Comparar com a etapa 1 (663 ms, 98 MB, 8,4 MB) e explicar crescimento grande.
- [ ] **Step 6: registrar no spec.** Seção "## Registro de execução — etapa 2", com a tabela do roteiro, as medidas e as pendências que ficam para a etapa 3. Commitar no TozzoBurger:

  ```bash
  git commit -m "docs: record Kotlin app stage 2"
  ```

- [ ] **Step 7: push do TozzoBurger.** `git push origin dev` e acompanhar o workflow `android-kotlin` até passar.
