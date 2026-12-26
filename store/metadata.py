"""Store texts in the three languages. `python3 store/metadata.py` checks the limits and writes store/texts/."""
import pathlib

URLS = {"support_url": "https://simplestcode.io/sail-weather/#support", "marketing_url": "https://simplestcode.io/sail-weather/",
        "privacy_url": "https://simplestcode.io/sail-weather/privacy/"}
LIMITS = {"name": 30, "subtitle": 30, "promotional_text": 170, "description": 4000, "keywords": 100}

TEXTS = {
"en": {
"name": "Sail Weather by simplestcode",
"subtitle": "Is this weekend good to sail?",
"promotional_text": "Open public weather data, made easy: wind, rain and waves around your boat. Free, no subscription, no ads, and nothing about you is collected.",
"keywords": "wind,waves,sailing,boat,marine,forecast,gust,knots,sea,rain,yacht,offline",
"description": """Is this weekend good for sailing? Open Sail Weather, look at the wind, the rain and the waves around your boat, and decide.

PUBLIC DATA, MADE EASY
Some of the best weather models in the world are run by public institutions, and their data is open to everyone. It is just not easy to read. Sail Weather is a simple and practical way to reach it: no subscription, no price, nothing to unlock.

EASY TO READ ON DECK
• Big numbers for wind and gust, colored by strength
• Short lines for what changes: when the wind rises, when it turns, when it rains
• Wind, gust, direction, rain, wave height and period, hour by hour
• Bright, high contrast screen for the sun and a dark one for the night
• Touch and hold the map to see the forecast of another place, and plan the weekend from home

READY WHEN THE SIGNAL IS NOT
• The map and the last forecast stay on your device, so the app opens at once, even without internet
• It updates by itself when there is a connection and always shows how old the forecast is

NOTHING ABOUT YOU
• We do not collect, store or share anything about you
• No account, no ads, no analytics, no tracking
• Your exact position stays on your device

BESIDE YOUR CHARTS
On iPad, keep it next to your navigation app. Sail Weather is only about the weather: it has no charts, depths or routes.

WHERE
Coasts of Brazil, the United States (without Alaska and Hawaii) and Europe. Knots, meters and millimeters. In English, Spanish and Brazilian Portuguese.

KNOW THE LIMITS
A forecast is an estimate, and the sea can be different, mainly in small bays and sheltered water. The app helps you decide, but it cannot tell you that it is safe to go. Check the official warnings too.

Forecast: ECMWF, from the open data of Open-Meteo.com (CC BY 4.0). Map: © OpenStreetMap contributors (ODbL)."""},
"es": {
"name": "Vela y Tiempo by simplestcode",
"subtitle": "¿Buen fin de semana a vela?",
"promotional_text": "Datos públicos del tiempo, fáciles de usar: viento, lluvia y olas junto a tu barco. Gratis, sin suscripción, sin anuncios y sin recopilar nada sobre ti.",
"keywords": "viento,olas,vela,navegar,barco,mar,pronóstico,racha,nudos,lluvia,velero,náutica",
"description": """¿Este fin de semana es bueno para navegar? Abre Vela y Tiempo, mira el viento, la lluvia y las olas alrededor de tu barco, y decide.

DATOS PÚBLICOS, FÁCILES DE USAR
Algunos de los mejores modelos del tiempo del mundo son de instituciones públicas, y sus datos están abiertos a todos. Solo que no son fáciles de leer. Vela y Tiempo es una forma simple y práctica de llegar a ellos: sin suscripción, sin precio, sin nada que desbloquear.

FÁCIL DE LEER EN CUBIERTA
• Números grandes para el viento y la racha, con color según la fuerza
• Líneas cortas para lo que cambia: cuándo sube el viento, cuándo rola, cuándo llueve
• Viento, racha, dirección, lluvia, altura y período de las olas, hora a hora
• Pantalla clara y de alto contraste para el sol, y oscura para la noche
• Mantén pulsado el mapa para ver el pronóstico de otro lugar y planear el fin de semana desde casa

LISTA CUANDO NO HAY SEÑAL
• El mapa y el último pronóstico quedan en tu dispositivo: la app abre al instante, incluso sin internet
• Se actualiza sola cuando hay conexión y siempre muestra la antigüedad del pronóstico

NADA SOBRE TI
• No recopilamos, guardamos ni compartimos nada sobre ti
• Sin cuenta, sin anuncios, sin estadísticas de uso, sin seguimiento
• Tu posición exacta se queda en tu dispositivo

JUNTO A TUS CARTAS
En el iPad, tenla al lado de tu app de navegación. Vela y Tiempo trata solo del tiempo: no tiene cartas, profundidades ni rutas.

DÓNDE
Costas de Brasil, Estados Unidos (sin Alaska ni Hawái) y Europa. Nudos, metros y milímetros. En español, inglés y portugués de Brasil.

CONOCE LOS LÍMITES
Un pronóstico es una estimación y el mar puede ser distinto, sobre todo en bahías pequeñas y aguas abrigadas. La app te ayuda a decidir, pero no puede decirte que es seguro salir. Consulta también los avisos oficiales.

Pronóstico: ECMWF, de los datos abiertos de Open-Meteo.com (CC BY 4.0). Mapa: © colaboradores de OpenStreetMap (ODbL)."""},
"pt-BR": {
"name": "Vela e Tempo by simplestcode",
"subtitle": "Dá para velejar neste sábado?",
"promotional_text": "Dados públicos do tempo, fáceis de usar: vento, chuva e ondas em volta do seu barco. Grátis, sem assinatura, sem anúncios e sem coletar nada sobre você.",
"keywords": "vento,ondas,vela,velejar,barco,mar,previsão,rajada,nós,chuva,veleiro,náutica",
"description": """Este fim de semana está bom para velejar? Abra o Vela e Tempo, veja o vento, a chuva e as ondas em volta do seu barco e decida.

DADOS PÚBLICOS, FÁCEIS DE USAR
Alguns dos melhores modelos de tempo do mundo são de instituições públicas, e seus dados são abertos a todos. Só não são fáceis de ler. O Vela e Tempo é um jeito simples e prático de chegar a eles: sem assinatura, sem preço, sem nada para desbloquear.

FÁCIL DE LER NO CONVÉS
• Números grandes para vento e rajada, com cor conforme a força
• Linhas curtas para o que muda: quando o vento sobe, quando vira, quando chove
• Vento, rajada, direção, chuva, altura e período das ondas, hora a hora
• Tela clara e de alto contraste para o sol, e escura para a noite
• Toque e segure no mapa para ver a previsão de outro lugar e planejar o fim de semana de casa

PRONTO QUANDO O SINAL NÃO ESTÁ
• O mapa e a última previsão ficam no seu aparelho: o app abre na hora, mesmo sem internet
• Atualiza sozinho quando há conexão e sempre mostra a idade da previsão

NADA SOBRE VOCÊ
• Não coletamos, guardamos nem compartilhamos nada sobre você
• Sem conta, sem anúncios, sem estatísticas de uso, sem rastreamento
• Sua posição exata fica no seu aparelho

AO LADO DAS SUAS CARTAS
No iPad, deixe ao lado do seu app de navegação. O Vela e Tempo cuida só do tempo: não tem cartas, profundidades nem rotas.

ONDE
Costas do Brasil, dos Estados Unidos (sem Alasca e Havaí) e da Europa. Nós, metros e milímetros. Em português, inglês e espanhol.

CONHEÇA OS LIMITES
Previsão é estimativa, e o mar pode estar diferente, principalmente em baías pequenas e águas abrigadas. O app ajuda você a decidir, mas não pode dizer que é seguro sair. Consulte também os avisos oficiais.

Previsão: ECMWF, pelos dados abertos da Open-Meteo.com (CC BY 4.0). Mapa: © colaboradores do OpenStreetMap (ODbL)."""},
}

root = pathlib.Path(__file__).parent / "texts"
for language, texts in TEXTS.items():
    folder = root / language
    folder.mkdir(parents=True, exist_ok=True)
    for field, text in {**texts, **URLS}.items():
        size = len(text.encode()) if field == "keywords" else len(text)
        assert size <= LIMITS.get(field, 9999), f"{language} {field}: {size}"
        if field in LIMITS:
            print(language, field, f"{size}/{LIMITS[field]}")
        (folder / f"{field}.txt").write_text(text + "\n")
