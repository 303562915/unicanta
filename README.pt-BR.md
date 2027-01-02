<div align="center">

# Canta · unicanta

**Desinstalar apps do sistema sem root**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | **Português (BR)** | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Baseado no projeto upstream Canta, autorizado pelo [Shizuku](https://shizuku.rikka.app/),
nome do pacote `io.github.a303562915.unicanta`, codinome interno **unicanta**.

</div>

---

## O que este fork faz

O Canta upstream é «escolher o app → tocar na lixeira → desinstalar». Este fork complementa, em cima disso, as três coisas
**antes e depois da desinstalação**: saber o que você está removendo (regras de dispositivo + planos da comunidade),
perceber quando algo deu errado (sinais de resgate + proteção em lote) e **não depender do servidor upstream**
(backend de telemetria próprio, com auto-hospedagem totalmente offline).

| Item | Upstream | Este fork |
|---|---|---|
| Idioma da interface | majoritariamente em inglês | tradução completa para chinês, nomes de apps e itens de configuração em chinês |
| ID do app | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Backend de telemetria | servidor upstream | Cloudflare Workers + D1; referência independente em `server/node` |
| Sugestões de desinstalação | listas genéricas de debloat | regras de segurança por **marca / modelo / versão da ROM** |
| Sinal de resgate | nenhum | novo evento `restored` (build inalterado mas reinstalado = resgate manual), contabilizado à parte na pontuação |
| Desinstalação em lote | executa direto | alerta antes de lotes grandes, listando «pacotes instalados depois do último lote» |
| Planos da comunidade | nenhum | enviar / ler / curtir / comentar, com deduplicação por identidade de instalação |
| Adaptação de ROM | algumas ROMs não leem a lista de pacotes | fallback e entrada de autorização para a lista de pacotes oculta do HyperOS / MIUI |

---

## Principais mudanças

### 1. Telemetria com Cloudflare

O cliente (`util/Telemetry.kt`) envia análises opcionais de pacotes ao serviço Cloudflare deste projeto. O código do Worker e as migrações D1 estão publicados em [`edge/`](edge/).

| Rota | Finalidade |
|---|---|
| `POST /api/v1/telemetry-challenges` | Emitir um desafio de Proof of Work de uso único |
| `POST /api/v1/telemetry-events` | Validar e aceitar eventos anônimos de pacotes |
| `GET /api/v1/package-scores` | Ler as pontuações globais agregadas de pacotes no D1 |

As pontuações específicas de ROM também usam os snapshots públicos offline. O cliente não tem mais endpoint de banco de dados antigo nem configuração de compilação para chave API. A compilação e a validação acontecem no GitHub Actions.

[`server/node/`](server/node/) permanece como implementação SQLite independente do protocolo de telemetria original e referência para implantações separadas; o aplicativo atual usa as rotas Cloudflare acima.

**O Proof of Work é igual ao do cliente `util/Pow.kt`**, o servidor não precisa confiar no que o cliente informa:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Repetir a mesma challenge é recusado; se o payload for adulterado, a verificação de PoW falha.

### 2. Evento `restored` e proteção para desinstalação em lote

Tipos de evento: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` é novo neste fork: um pacote é reinstalado sem que o número de build mude, o que só pode ter sido feito à mão —
é a única fonte de dados para «este lote de desinstalação salvou um tijolo» e também o sinal de maior peso na pontuação.

Comportamento de interface correspondente: quando o lote de desinstalação é grande demais, aparece primeiro o
`UnsafeSelectionDialog`; pacotes que surgiram depois do último lote são citados pelo nome; lotes que já foram resgatados
aparecem separados na lista (`RestoreSuspectsDialog`).

Limiares de pontuação (definidos neste projeto, o upstream não os divulga):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Página de segurança do dispositivo e regras de desinstalação

`util/SafetyRules.kt` eleva «este pacote pode ser removido?» de uma checagem por nome de pacote para uma
**checagem por dispositivo**: as regras vêm de `files/safety_rules.json`, casam por `brand / model / rom / romVersion` e
produzem três níveis `SAFE` / `RISKY` / `CRITICAL`. O perfil do dispositivo (incluindo fingerprint) é usado só localmente
e **não é enviado** — exatamente o que a telemetria promete não enviar.

`SafetyRulesScreen` tem duas abas: ocorrências das regras locais + entrada para os planos da comunidade.

### 4. Planos da comunidade

`data/community/PlanRepository.kt`: um plano = um conjunto de pacotes que um celular removeu e que já foi validado por uma
reinicialização. Suporta envio, leitura completa, curtidas e comentários; cada instalação tem identidade própria e só quem
enviou pode apagar o próprio plano; envios de teste são marcados e não entram no ranking normal. O conteúdo da comunidade é fornecido pelo Cloudflare D1; o esquema público está em [`edge/migrations/`](edge/migrations/) e as regras de acesso em [`edge/src/`](edge/src/).

### 5. Reformulação da interface

- Barra inferior flutuante em cápsula `FloatingPillBar`: cantos arredondados foscos, ícone em cima e texto embaixo, quatro
  entradas com rótulos fixos em chinês;
- a primeira aba agora é um **ranking de desinstalação movido por curtidas**;
- linhas da lista mais compactas, estado selecionado em cápsula mais larga;
- **página de truques do sistema** (`TweaksScreen` + `util/RomTweaks.kt`): ordenada em cinco grupos
  Xiaomi / OPPO / vivo / Huawei / Samsung, o grupo do aparelho vem primeiro e o título diz direto «disponível neste
  aparelho» em vez do nome da fabricante mais uma linha «seu sistema»; só esses cinco grupos, sem «outros» e sem «geral»;
  dentro do grupo ficam funções clicáveis — restaurar todos os apps desinstalados: um toque mostra antes um aviso para
  confirmar quantos serão reinstalados, depois restaura um por um, com o comando equivalente `pm install-existing`;
- página de detalhes do plano, diálogo de envio, lista de comentários.

### 6. Adaptação de ROM e permissões

- `hasInstalledAppsPermission()` passa a usar explicitamente `packageManager.checkPermission(...)`, senão em algumas ROMs
  a consulta de permissão retorna sempre `false`;
- pede `com.android.permission.GET_INSTALLED_APPS` em tempo de execução;
- lê a lista de pacotes preferencialmente pelo runtime privilegiado; quando não consegue, mostra um diálogo que orienta a
  ativar a chave «lista de pacotes» da ROM (HyperOS / MIUI);
- essa entrada de autorização fica sempre visível na interface, não escondida nas configurações.

### 7. Compilação e CI

- `applicationId` próprio, release com compressão R8 e as regras keep que faltavam completadas;
- timeout no download do Gradle wrapper, para o CI não travar puxando a distribution;
- `pull_request_build.yml` — verifica os testes compartilhados e as compilações Android, desktop e WASM dos PRs.
- `build.yml` — executa os testes e gera o Debug APK das alterações em `master`.
- `development-release.yml` — publica a pré-versão contínua `dev` assinada a cada push em `master`.
- `release.yml` — publica uma versão estável assinada com checksums e atestação por tag `v*` ou execução manual.

---

## Instalação

Igual ao upstream: precisa do Shizuku (no Android 16 recomendamos o [fork](https://github.com/thedjchi/Shizuku)).

1. Instale e ative o [Shizuku](https://shizuku.rikka.app/guide/setup/);
2. Instale o APK compilado neste repositório — vá direto à [página de download](https://303562915.github.io/unicanta/)
   ou às [Releases](https://github.com/303562915/unicanta/releases) e pegue o pacote assinado; não precisa compilar nada;
3. Escolha o app → toque na lixeira.

> [!Warning]
> **Aviso de responsabilidade**: use por sua conta e risco. Desinstalar **apps críticos** causa bootloop, e só resta o reset
> de fábrica. Alguns apps oplus são conhecidos por recusar a desinstalação, veja a issue #338 no upstream.

## Compilação

**Sem compilação local**: todas as compilações e validações acontecem no GitHub Actions. Não é preciso preparar JDK nem cache do Gradle localmente.

- `pull_request_build.yml` — verifica os testes compartilhados e as compilações Android, desktop e WASM dos PRs.
- `build.yml` — executa os testes e gera o Debug APK das alterações em `master`.
- `development-release.yml` — publica a pré-versão contínua `dev` assinada a cada push em `master`.
- `release.yml` — publica uma versão estável assinada com checksums e atestação por tag `v*` ou execução manual.

## Regressão local

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Cobre: escrita normal, repetição de challenge recusada, payload adulterado → falha de PoW, tipo de evento inválido, os
cinco verdict, consultas por versão de ROM e por família, `purge_raw_events`.

## Privacidade

- Só guardamos `brand` / família da ROM / versão principal da ROM / SDK, além do tipo de evento e do bucket de lote;
- modelo, número de build, fingerprint e ID de instalação **nunca são enviados**;
- eventos brutos são descartados após 35 dias por `purge_raw_events()`, ficando só as agregações;
- O código em [`edge/`](edge/) descreve as leituras, escritas e verificações de identidade atuais no Cloudflare. As interfaces públicas fornecem conteúdo público e dados agregados; os detalhes estão na [política de privacidade](privacy_policy.md).

## Diretórios

| Caminho | Conteúdo |
|---|---|
| `composeApp/` | UI e lógica de negócio compartilhadas (Compose Multiplatform) |
| `androidApp/` | casca Android, manifesto, ícone |
| `desktopApp/` `webApp/` | cascas de desktop e web |
| `server/node/` | backend auto-hospedado de arquivo único + testes e2e |
| `docs/` | site de documentação VitePress |
| `packages/` | pacotes auxiliares específicos de plataforma |

## Pendências conhecidas

- Este fork não faz assinatura nem distribuição de release; o `build.yml` já suporta gerar Release APK depois de configurar
  secrets como `CANTA_KEYSTORE_BASE64`, e sem configuração pula o job automaticamente.

## Agradecimentos

- **Canta**: a base deste projeto;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): fonte das listas de debloat e das recomendações de segurança;
  > O cliente **não** se conecta direto ao upstream: o `bloat-list-sync.yml` sincroniza semanalmente o `uad_lists.json` do
  > upstream para `site/bloat/bloat_list.json` neste repositório (com `_sync_meta.json` registrando o commit do upstream),
  > e o app lê por padrão essa cópia auto-hospedada.
  > Discordâncias de nível não vão para o upstream nem para o banco, e sim para `site/bloat/level_fixes.json` deste
  > repositório: quem quiser mudar abre uma issue seguindo `.github/ISSUE_TEMPLATE/level-correction.md`, o mantenedor
  > aplica a etiqueta `level-fix-confirm`, o `bloat-corrections.yml` confere e faz o merge nesse arquivo, e em uma semana
  > vale em todos os celulares, sem precisar de release.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- Ícones do [icon kitchen](https://icon.kitchen).

Fingerprints SHA-256 do certificado do pacote de release do upstream (para verificar o pacote **upstream**, não os
artefatos deste fork):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Capturas de tela

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Tela principal | Busca | Desinstalação |

As capturas vêm da versão upstream; a interface deste fork já usa barra inferior em cápsula e rótulos em chinês.
