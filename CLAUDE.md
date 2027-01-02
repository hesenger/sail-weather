# Sail Weather

App universal (iPad e iPhone) que mostra o tempo em uma área grande em volta do GPS, nas costas do Brasil, dos Estados Unidos e da Europa (uso principal: Angra dos Reis e baía da Ilha Grande): vento, chuva e ondas, agora e nas próximas horas, de forma fácil de entender. O Navionics continua cuidando de navegação, cartas, profundidade e perigos.

**Status em 26/12/2026:** etapa 1 pronta e testada nos simuladores. Falta o teste no iPhone. A etapa 2 só começa com aprovação.

## Repositório

`ios/` app, `data/` captura em Go (GPL-2.0), `worker/` porta de gravação, `shared/` mapa, formato e arquivos de teste, `store/` textos e imagens da loja. Visão geral no `README.md`. Nenhum código de `data/` pode entrar nos apps. Toda dependência nova entra em `LICENSES.md` e na tela de licenças.

O repositório é público: nada de segredos, dados pessoais ou notas particulares (estas ficam em `CLAUDE.local.md`, fora do Git).

## Regras permanentes

- Conversa e documentação em português do Brasil. Interface em português, inglês e espanhol: todo texto novo entra nos três. Código, arquivos, tabelas, comentários, testes e commits em inglês. Sem atribuição a IA em commits.
- Textos da interface só no String Catalog.
- Uma etapa por vez. No fim: compilar, testar, conferir nos dois simuladores, entregar o roteiro de teste no iPhone e parar.
- Consultar a documentação oficial antes de usar API ou biblioteca. Dizer o que não foi verificado.
- GPS real, bateria, calor e leitura no sol só são concluídos depois de conferidos no aparelho.
- A interface lê apenas do SQLite. Dado ausente é `NULL`, nunca zero. Dado antigo nunca aparece como novo.
- Nunca afirmar ou sugerir que é seguro sair.
- Sem contas, analytics ou anúncios. O único servidor é o de arquivos de previsão. Dependências: apenas GRDB e MapLibre.
- Aparência: kit do Claude Design (2026-12-25). Vento e rajada em campos coloridos pela força do próprio valor (azul até 10 nós, amarelo 11 a 16, vermelho 17 ou mais), sempre com o número. Fonte Archivo, ícones Phosphor. Ícone do app: "vela agulha", fundo azul.
- As notas do rodapé (posição, aviso de ondas em baía abrigada) ficam nos detalhes da sincronização. Previsão antiga e GPS sem posição continuam avisados no painel. Barco parado não recebe posição nova, então a idade da posição fica só nos detalhes.
- Fonte única da previsão: arquivos em `https://sailweather-data.simplestcode.io/v1/`, publicados por `data/` (GitHub Actions, duas tentativas por hora). O app não chama a API da Open-Meteo.
- Idioma: o do aparelho, ou o escolhido em Sincronização > Tela > Idioma, com troca imediata (`Language.swift`). Fora de PT, EN e ES, o app usa inglês.
- Identificador do app: `io.simplestcode.sailweather`. O nome na tela segue a língua do aparelho: "Sail Weather", "Vela e Tempo" (pt-BR) ou "Vela y Tiempo" (es). Projeto, repositório, arquivos e endereços usam sempre o nome em inglês.
- App totalmente grátis, sem anúncios e sem uso comercial.
- Funções de navegação ficam no Navionics e não entram neste app.

## Prioridade: interface instantânea

Mapa e previsão ficam salvos no aparelho. A rede só atualiza o banco, por trás, e nenhuma tela espera por ela.

- Sem tela de carregamento e sem spinner bloqueante. A única exceção é a primeira abertura, ainda sem dados: o mapa já aparece e o painel mostra o estado vazio com o botão de sincronizar.
- Ao abrir, a última previsão salva aparece junto com a primeira tela.
- As horas da área ficam em memória, já preparadas para desenho. Mover o controle de horário ou trocar de camada não consulta o banco nem a rede.
- Dados novos entram sem piscar e sem perder posição do mapa, rolagem, horário ou seleção.
- Leitura, validação e interpolação fora da main thread.

| Meta, medida no iPhone 16 Pro | Limite |
|---|---|
| Abrir o app até ver a previsão salva | 1 s |
| Consultas das telas principais | 50 ms |
| Resposta a toque, troca de aba ou de camada | 100 ms |
| Mover o mapa e o controle de horário | 60 quadros por segundo, sem engasgos |

Cada etapa mede essas metas e informa o resultado. Etapa que não cumpre a meta não está pronta.

## O que o app mostra

- **Agora:** vento, rajada, direção, chuva, ondas e temperatura do ar na minha posição, em números grandes. Uma linha com 4 blocos, sem ícones: chuva, ondas, temperatura e estado da sincronização. A temperatura é a prevista pelo modelo, em °C ou °F (padrão do aparelho, com escolha em Ajustes e detalhes). A chuva da hora atual é a medida, onde existe (pluviômetros do CEMADEN no Brasil, radares da NOAA nos EUA); as outras horas são previsão. Sem frases nem avisos sobre isso na tela principal: a origem aparece em Ajustes e detalhes.
- **Próximas horas:** linha do tempo de hora em hora, com destaque para mudanças: vento subindo ou virando, chuva chegando, onda crescendo.
- **Mapa da região:** cerca de 50 milhas náuticas para cada lado do GPS. Uma camada por vez: vento, chuva ou ondas. Um controle deslizante de horário mostra a evolução. Vento com setas e cores.
- **Tocar e segurar no mapa:** mostra a previsão daquele ponto, com a distância até o barco sempre ao lado dos números. O X ou o botão do GPS volta ao barco. O ponto fica salvo ao fechar o app. Sem favoritos, por decisão do dono do projeto.
- **Próximos dias:** tabela hora a hora, com até 7 dias.
- **Confiança:** aviso simples quando ECMWF, GFS e ICON divergem, com a comparação completa ao tocar.

## Ambiente conferido

| Item | Situação |
|---|---|
| Xcode | 27.0 (27A266a), Swift 6.4, SDK iOS 27.0 |
| Simuladores (iOS 27.0) | `Sail iPad Air 11 M4` e `iPhone Air`, usados pelos scripts |
| GRDB | 7.12.1 |
| MapLibre Native iOS | 7.1.0, iOS 15.5 ou superior |
| `pmtiles` 1.31.2, `tippecanoe` 2.79.0 | Instalados; geram o mapa base no Mac |

## Comandos

```bash
cd ios
(cd SailCore && swift test)            # testes de lógica, no Mac, em segundos
xcodebuild build-for-testing -project SailWeather.xcodeproj -scheme SailWeather -destination 'generic/platform=iOS Simulator' -derivedDataPath DerivedData ARCHS=arm64
tools/screenshots.sh                   # testes de interface e capturas nos dois simuladores, ao mesmo tempo
python3 tools/check_contrast.py        # contraste das cores de sol e de noite
../shared/basemap/build-basemap.sh 20261225   # refaz o mapa offline (shared/MapData)
tools/store-screenshots.sh && python3 ../store/pictures.py   # imagens da loja
(cd ../data && go test ./...)          # captura
```

`LIVE=1 swift test` também lê o servidor real, em Angra, Miami e Mallorca.

Argumentos de abertura, só em Debug: `-fakeWeather ok|offline|slow|dropMidway|invalid|stale`, `-fakePosition -23.1,-44.25`, `-databaseName nome.sqlite`, `-appearance light|dark`.

## Arquitetura

```
Arquivos no R2 -> TileProvider -> validação -> SQLite (GRDB, WAL) -> ValueObservation -> SwiftUI
Core Location -> posição atual -> centro da área
Mapa base (arquivo incluído no app) -> MapLibre
```

- **Projeto:** um target de app universal e um pacote Swift local, `SailCore`, com cálculos, banco e sincronização. A lógica é testada sem abrir o app.
- **Layout:** decidido pelo tamanho da janela, nunca pelo aparelho. Amplo: mapa e painel de previsão lado a lado. Intermediário: mapa e painel recolhível. Compacto: mapa, painel inferior arrastável e abas.
- **Mapa:** `MLNMapView` em um `UIViewRepresentable` próprio. Só referência para o GPS, igual para Brasil, EUA e Europa: costa, lagos grandes, cidades e nomes de mares e baías, nível 8 do OpenStreetMap, 9 MB dentro do app. Sem ruas, sem nomes de ilhas e sem profundidade. O MapLibre lê `mbtiles://` nativamente.
- **GPS:** só com o app aberto e com permissão "durante o uso". Funciona sem internet. Sem posição, usa a última conhecida e mostra a idade dela. Antes da primeira posição não há lugar padrão: o mapa mostra o Atlântico com as três costas, nada é baixado e o painel pede o GPS.
- **Identificadores e horários:** UUID nos registros do usuário; horários em UTC, exibidos no fuso do aparelho.
- **Unidades:** nós, milhas náuticas, metros, milímetros e °C (ou °F na tela; o banco guarda °C).

### Tabelas

`forecast_area` (uma linha: centro, rodada, horas), `forecast_point` (um ponto por linha, com as horas compactadas), `sync_state`, `last_position`.

### Área em volta do GPS

- Grade de 21 x 21 pontos, a cada 0,1 grau (1 grau para cada lado do barco), nos mesmos pontos dos arquivos. São sempre 4 blocos de 2 x 2 graus, cerca de 350 KB por rodada, com 73 horas.
- Cada ponto usa a célula mais próxima do modelo, mesmo na água. A API da Open-Meteo, por padrão, prefere uma célula em terra perto da costa; por isso os valores antigos eram diferentes.
- A área é baixada de novo quando o barco se afasta 15 milhas náuticas do centro. Sem internet, vale a área salva, e o app avisa quando a posição sai dela.
- Blocos longe da costa não são publicados: esses pontos ficam sem dado. Se o próprio barco está fora da cobertura, o app explica.
- Entre os pontos, o app interpola vento e chuva. Ondas não são interpoladas sobre terra nem a partir de pontos sem dado.

### API da Open-Meteo: conferido em 25/12/2026, útil para a comparação de modelos (etapa 3)

| Par | Vento e chuva | Ondas | Metadados da rodada |
|---|---|---|---|
| ECMWF | `ecmwf_ifs` (9 km) | `ecmwf_wam` (9 km) | `ecmwf_ifs`, `ecmwf_wam` |
| GFS | `gfs_seamless` (13 km; rajada vem do 0,25°) | `ncep_gfswave025` (0,25°) | `ncep_gfs013`, `ncep_gfs025`, `ncep_gfswave025` |
| ICON | `icon_seamless` (13 km) | `dwd_gwam` (0,25°) | `dwd_icon_global_native`, `dwd_gwam` |

- A rodada vem de `https://api.open-meteo.com/data/<modelo>/static/meta.json` (para ondas, `marine-api`). Não conta no limite de uso. Para vento, usar apenas o host `api`: o `marine-api` devolveu uma rodada de vento com mais de um ano.
- Vários modelos em um pedido: cada variável recebe o modelo como sufixo. Vários pontos: a resposta vira uma lista.
- Valores ausentes chegam como `null`. O ICON cobre cerca de 8 dias; ondas, no máximo 8 dias.
- **Zero falso:** dentro da baía, `ncep_gfswave025` devolveu altura, direção e período iguais a 0. Período 0 será tratado como dado ausente.
- **Ondas na baía:** em três pontos testados, dentro e fora da baía, o `dwd_gwam` usou a mesma célula. O app avisará que ondas dentro da baía abrigada podem não ser confiáveis. A própria Open-Meteo diz que a precisão na costa é limitada.
- A rajada não é igual entre modelos: no ECMWF é o máximo das 3 horas anteriores; no GFS e no ICON, da hora anterior. A comparação deve avisar.
- Uso gratuito não comercial: 10.000 chamadas por dia. Atribuição obrigatória (CC BY 4.0).

### Sincronização

1. Sincronizar ao abrir, ao voltar ao app, quando a internet retornar e a cada 30 minutos em uso. Em segundo plano, `BGAppRefreshTask`, sem horário garantido.
2. Ler o `index.json`. Se não há rodada nova e a área ainda serve, registrar a verificação e não baixar a previsão.
3. Havendo rodada nova, baixar os blocos em paralelo, validar e trocar em uma única transação.
4. Um `actor` garante uma sincronização por vez. Falha mantém os dados e agenda nova tentativa com espera progressiva.
5. "Sincronizado há" conta desde a última verificação completa com sucesso, mesmo sem rodada nova. "Idade da previsão" conta desde a hora da rodada.
6. No Modo de Dados Reduzidos, só os botões manuais baixam dados: "Sincronizar agora" e "Preparar saída", que baixa a área.
7. O barco e o ponto escolhido têm bancos separados (`SavedPlace.swift`), então ver outro lugar nunca apaga a previsão do barco. Ponto dentro da área salva do barco usa a previsão dele, sem baixar nada.

## Etapas

1. **Base:** mapa offline, minha posição, banco, sincronização da área, indicador e tela "Agora" com as próximas horas.
2. **Mapa do tempo:** camadas de vento, chuva e ondas, controle de horário (tocar e segurar em um ponto já existe).
3. **Próximos dias e confiança:** tabela hora a hora e comparação de modelos.
4. **Uso no barco:** limites configuráveis com destaque, modo noturno vermelho e ajustes de leitura no sol.
5. **Backup:** exportar, restaurar e mesclar ajustes por UUID, sem duplicar nem apagar.

Cada etapa inclui testes automatizados com fixtures, o provider falso (sem internet, rede lenta, queda, resposta inválida, dados vencidos) e screenshots nos dois simuladores, nas orientações, larguras e modos de cor já existentes. O teste real é no iPhone; o do iPad fica pendente até haver aparelho.

## Decisões propostas

- **Limites iniciais:** vento 20 nós, rajada 25 nós, onda 1,5 m. São apenas valores de partida.
- **Divergência entre modelos:** destacar diferença de 5 nós no vento, 8 na rajada ou 45° na direção (direção só com vento acima de 5 nós).
- **Previsão vencida:** rodada com mais de 18 horas, configurável.
- **Versão mínima:** iOS e iPadOS 26. Testado apenas no 27.
- **Sol e noite:** Cores próprias em `Palette.swift`, com contraste mínimo de 7:1 nos textos, fundo branco para o sol e preto para a noite. Um botão no mapa troca com um toque.
- **Meia tela no iPad:** cerca de 590 pontos de largura, usa o painel inferior arrastável, porque dois painéis lado a lado ficariam estreitos.

## Ainda não verificado

- Versão do iOS no iPhone 16 Pro.
- Meta de 1 s na abertura, 60 quadros por segundo, GPS real, bateria e leitura no sol: só no iPhone. No simulador, os dados salvos ficam prontos em cerca de 20 ms (Release), antes da primeira tela.
- Atualização em segundo plano (`BGAppRefreshTask`): programada, nunca vista rodar.
- Modo escuro automático pelo sistema: o simulador não troca a aparência nem no app Ajustes. A troca manual funciona.
- Fluidez do mapa com setas e cores ao mover o controle de horário.
