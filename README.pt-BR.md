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
| Backend de telemetria | servidor upstream | projeto Supabase próprio, ou `server/node` de arquivo único auto-hospedado |
| Sugestões de desinstalação | listas genéricas de debloat | regras de segurança por **marca / modelo / versão da ROM** |
| Sinal de resgate | nenhum | novo evento `restored` (build inalterado mas reinstalado = resgate manual), contabilizado à parte na pontuação |
| Desinstalação em lote | executa direto | alerta antes de lotes grandes, listando «pacotes instalados depois do último lote» |
| Planos da comunidade | nenhum | enviar / ler / curtir / comentar, com deduplicação por identidade de instalação |
| Adaptação de ROM | algumas ROMs não leem a lista de pacotes | fallback e entrada de autorização para a lista de pacotes oculta do HyperOS / MIUI |

---

## Principais mudanças

### 1. Backend de telemetria próprio

O cliente `util/Telemetry.kt` só conhece quatro RPC, então trocar de backend é só trocar duas constantes:

| RPC | Requisição | Retorno |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, de uso único, válido por 10 minutos |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | agregação global por pacote |
| `package_scores_for` | `{p_rom, p_rom_version}` | agregação da ROM indicada (`-1` = nível de família) |

Duas implementações de servidor, protocolo idêntico. O repositório público publica apenas a versão auto-hospedada;
**o lado do banco gerenciado (schema, migrações, fixtures de pontuação e instruções de implantação) não é publicado com o
repositório**, ficando apenas na máquina do autor.

- **Auto-hospedagem em arquivo único**: `server/node/server.mjs`, com SQLite embutido (`node:sqlite`, sem compilar módulos
  nativos); basta `node server.mjs`, variáveis de ambiente `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`.

O cliente aponta por padrão para o projeto próprio. A compilação acontece apenas no **GitHub Actions**, disparada
automaticamente a cada push (testes → Debug APK → Release APK, veja `.github/workflows/build.yml`); **não há compilação
local**. Para trocar o backend de telemetria, basta passar `-Pcanta.telemetry.baseUrl` / `-Pcanta.telemetry.apiKey` no
Actions.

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
enviou pode apagar o próprio plano; envios de teste são marcados e não entram no ranking normal. Esses objetos vêm do banco
do servidor, cujo schema não é publicado com o repositório público.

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
- **sem compilação local**: o `build.yml` compila **a cada push** — testes → Debug APK → Release APK (só roda com chave de
  assinatura configurada), artefatos e relatórios de teste ficam como artifact;
- o `fork-ci.yml` roda os testes gerais em **todos os branches** e gera o debug APK; no `workflow_dispatch` dá para
  sobrescrever endpoint e key de telemetria (`telemetry_base_url` / `telemetry_api_key`).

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

**Sem compilação local**: toda compilação acontece no GitHub Actions e é **disparada automaticamente a cada push**
(`push` em qualquer branch, incluindo o disparo manual `workflow_dispatch`).

Veja [`.github/workflows/build.yml`](.github/workflows/build.yml); um build completo inclui:

1. **Testes**: `:composeApp:desktopTest`; se falhar, bloqueia os builds seguintes;
2. **Debug APK**: `:androidApp:assembleDebug`, artefato e SHA-256 enviados como artifact;
3. **Release APK**: `:androidApp:assembleRelease` (compressão R8), executado só quando o repositório tem a chave de
   assinatura `CANTA_KEYSTORE_BASE64` (além de `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`); sem configuração o job
   é pulado automaticamente e testes e Debug APK continuam saindo. **Em push para master este job não roda**: no mesmo push
   o `development-release.yml` já gera o APK assinado, compilar de novo só queima runner; no `workflow_dispatch` manual ele
   continua rodando.

Para apontar temporariamente para outro backend de telemetria, use as duas entradas de dispatch do `fork-ci.yml`,
`telemetry_base_url` / `telemetry_api_key` (o `build.yml` não tem esse par de entradas). Localmente não é preciso preparar
JDK nem cache do Gradle.

## Regressão local

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Cobre: escrita normal, repetição de challenge recusada, payload adulterado → falha de PoW, tipo de evento inválido, os
cinco verdict, consultas por versão de ROM e por família, `purge_raw_events`.

Os testes de migração do lado do banco gerenciado (PGlite + migrações + asserções de plano/comentário) rodam localmente e
não são publicados com o repositório.

## Privacidade

- Só guardamos `brand` / família da ROM / versão principal da ROM / SDK, além do tipo de evento e do bucket de lote;
- modelo, número de build, fingerprint e ID de instalação **nunca são enviados**;
- eventos brutos são descartados após 35 dias por `purge_raw_events()`, ficando só as agregações;
- a tabela bruta tem RLS ativado e **nenhuma policy**: o anon só pode chamar RPC, leitura direta da tabela não devolve
  dados; funções internas não são abertas para `anon` / `authenticated`.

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
