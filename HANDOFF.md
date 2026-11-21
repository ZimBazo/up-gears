# UpGears Arena — передача проекта

Документ для того, кто продолжает работу. Он описывает, что уже сделано, где что лежит, какие правила
нельзя нарушать и на какие грабли уже наступали. Читать вместе с `PLAN.md` (там история решений и
разборы багов).

---

## 1. Что это за проект

Серверно-авторитетный мод на **Team Deathmatch** для Minecraft **1.21.1 / NeoForge 21.1.267** (Java 21).
Формат: две команды (blue/red), раунд 4 минуты, победа по числу убийств. Мод готовит арену: точки
появления (в том числе маркерами-блоками), выдаёт комплекты оружия из **TaCZ (Timeless and Classics
Zero) 1.2.0-hotfix**, считает убийства/смерти/ассисты, рисует HUD (счёт, таймер, килфид), показывает
CS-подобный килфид, даёт меню выбора комплекта и боевую обратную связь (hit marker + звуки).

Целевой модпак — профиль `UpGears` в Modrinth App; там же лежат TaCZ, Superb Warfare, Carpet, GD656.

**Главный принцип: всё, что влияет на матч, решает сервер.** Клиент только рисует и отправляет запросы.

---

## 2. Стек, сборка, проверка

- `gradle.properties`: `minecraft_version=1.21.1`, `mod_id=upgearsarena`, `mod_version=1.0.0`.
- NeoForge 21.1.267, Parchment mappings, ModDevGradle.
- Зависимости: только TaCZ (`compileOnly` + `localRuntime` + `testRuntimeOnly`). **Внешних UI-библиотек
  нет** — LDLib2 удалён (см. §9), свои экраны рисуются вручную.
- JUnit 5 через `unitTest`-блок ModDevGradle; тесты живут в модифицированном окружении (TaCZ доступен).

Команды:

```bash
cd /Users/zimbazo/Documents/CodeProjects/up-gears
./gradlew build                 # сборка + тесты (сейчас 79 тестов, все зелёные)
./gradlew test                  # только тесты
./gradlew runServer             # дедик для проверки загрузки (остановить pkill -f runServer)
./gradlew runClient             # клиент (нужен дисплей)
```

Установка в тестовый профиль:

```bash
cp build/libs/upgearsarena-1.0.0.jar \
   "$HOME/Library/Application Support/ModrinthApp/profiles/UpGears/mods/upgearsarena-1.0.0.jar"
shasum -a 256 build/libs/upgearsarena-1.0.0.jar   # сверить с профилем
```

Профиль: `/Users/zimbazo/Library/Application Support/ModrinthApp/profiles/UpGears/mods/`
(там же `tacz-neoforge-1.21.1-1.2.0-hotfix.jar`, `superbwarfare-…`, `neoforge-carpet-…`,
`gd656killicon-…`, `kotlinforforge-…`).

Логи прогонов удобно писать в `/tmp/*.log` и грепать `Done (…)! For help`, `ERROR`, `Exception`.

---

## 3. Карта кода (`src/main/java/dev/upgears/arena/`)

### Ядро (сервер)

| Файл | Ответственность |
|---|---|
| `UpGearsArena.java` | вход: регистрация блоков/предметов/вкладки, `ArenaConfig` (COMMON) и `ArenaClientConfig` (CLIENT), `ArenaPayloads::register`, события |
| `ArenaConfig.java` | серверный TOML: длительность раунда, защита спавна, окно ассистов, порог движения |
| `ArenaClientConfig.java` | клиентский TOML: `hudScale`, показ счёта, килфид и его отступы, hit marker, звуки, громкость; чтение через хелперы, терпящие незагруженный конфиг |
| `game/MatchState.java` | вся логика матча: фазы, команды, статы, защита спавна (окна + settle-тики), выдача комплектов, килфид, `HitFeedback`, окна меню (`windowId`), `recordGunHit/recordDeath`, `respawn` |
| `game/ArenaSpawnData.java` | `SavedData`: точки спавна по измерениям (ручные и по маркерам), переживает рестарт |
| `game/LoadoutCategory.java` | категории TaCZ (`pistol/sniper/dmr/rifle/shotgun/smg/rpg/mg/other`), порядок, ключи перевода |
| `game/PlayerStats.java`, `game/TeamSide.java` | статистика и команда |
| `event/ArenaEvents.java` | события NeoForge: вход, респавн, тик, урон/смерть, выброс предметов, Carpet-боты |
| `command/ArenaCommands.java` | `/arena join/start/stop/status/spawn/…`, `debug killfeed|hud|loadout|hit` |
| `block/SpawnMarkerBlock(s).java` | маркер-блок: не выбирается, ломается только с маркером в руке, свой RenderType |

### Сеть

`network/ArenaPayloads.java` — все payload'ы (NeoForge `CustomPacketPayload` + `StreamCodec`):
`LoadoutState` (с `windowId`), `SelectLoadout`, `MatchHudState`, `KillFeedUpdate`, `ScoreboardState`,
`MarkerPositions`, `HudPreview`, `HitFeedback`. `network/LoadoutOption.java` — элемент каталога.

**Правило:** `LoadoutState` несёт монотонный `windowId`; клиент игнорирует состояния старее текущего
окна. Закрытие меню всегда приходит с новым id, поэтому «открытие» и «закрытие» не могут перепутаться.

### Клиент

| Файл | Ответственность |
|---|---|
| `client/ArenaClient.java` | HUD (счёт, килфид, скорборд), состояние меню, открытие/закрытие экрана выбора, обработка клавиш пикера, `pickLoadout`, кэши иконок |
| `client/ArenaClientEvents.java` | сброс клиентского состояния при выходе с мира/релоуде |
| `client/LoadoutSession.java` | модель меню без Minecraft: каталог, табы, курсор, выбор, окна, секунды |
| `client/LoadoutScreen.java` | **экран выбора комплекта, рисуется вручную** (панель, скобки, табы, сетка, скроллбар, футер, ввод) |
| `client/LoadoutLayout.java` | чистая геометрия экрана (панель/шапка/табы/вьюпорт/карточки/скроллбар/хит-тест) |
| `client/GunIcons.java` | силуэты TaCZ: размер PNG из заголовка, кэш, fitted quad + `flush()` |
| `client/HudScale.java` | масштаб HUD вокруг якоря (килфид от правого верхнего угла, счёт от верхнего центра) |
| `client/ui/HudPalette.java` | единственный источник цветов UI (панель, hairline, текст, акцент, BLUE/RED, GOOD/WARN) |
| `client/ui/HudPanel.java` | примитивы: `fill` со сбросом цвета шейдера, `outline`, `cornerBrackets`, `separator`, `accentBar`, `panel` |
| `client/KillFeedState.java` | модель килфида (5 строк, 7.5 с, затухание) |
| `client/HitFeedbackState.java` / `HitFeedback.java` | hit marker + звуки: тайминги (чистая логика) и отрисовка/проигрывание |

Ресурсы: `assets/upgearsarena/lang/{en_us,ru_ru}.json` (одинаковые наборы ключей), модели/blockstates
маркеров, текстуры `blue_spawn.png`/`red_spawn.png`. **Никакой сторонней графики в jar нет** —
иконки оружия и лицо скелета для хедшота читаются из ресурсов модов/ванилы во время работы.

---

## 4. Инварианты (не нарушать)

1. **Сервер решает всё про матч.** Клиент не может открыть/закрыть меню, выдать себе оружие, засчитать
   попадание или убийство. Сигналы приходят только пакетами.
2. **Никакого jar-in-jar** для сторонних модов; внешних зависимостей сейчас вообще нет.
3. **HUD не должен открывать игровое меню**: единственный экран — пикер комплекта, он не ставит игру на
   паузу (`isPauseScreen() == false`) и закрывается сам, когда сервер закрывает окно.
4. **Свои настройки управления не навязывать**: клавиши пикера — отдельные `KeyMapping`; при открытом
   экране `KeyMapping` не срабатывают, поэтому экран сам обрабатывает сырые коды клавиш.
5. **`./gradlew build` всегда зелёный**, тесты не удалять; новая чистая логика — с юнит-тестами.
6. **Не включать** `show_kill_message` в Superb Warfare и не включать пресеты GD656: килфид рисуем мы.
7. Тексты — в оба языковых файла, наборы ключей должны совпадать.

---

## 5. Текущее состояние UI

### Пикер комплекта
`LoadoutScreen` (Screen) + `LoadoutLayout` (пиксельная геометрия) + `GunIcons` (силуэты).
Визуальный язык: плоская тёмная панель, открытые L-образные скобки по углам, тонкий разделитель под
шапкой, один акцентный цвет, без градиентов, затухание 180 мс. Сетка обрезается `enableScissor`,
текст обрезается по ширине шрифта с `...`.

Сетка: **две карточки в ряд**, ширина делит вьюпорт поровну, поэтому свободного места слева от
скроллбара нет:

```
columns     = viewportWidth >= 2 * MIN_CARD_WIDTH(110) + CARD_GAP(6) ? 2 : 1
cardWidth   = (viewportWidth - CARD_GAP * (columns - 1)) / columns
columnPitch = cardWidth + CARD_GAP
```

`cardWidth`/`columnPitch` — поля экземпляра (не константы), их обязаны использовать `card(i)`, `cardAt`
и `contentHeightFor`, иначе клики разойдутся с нарисованными прямоугольниками. `LoadoutLayoutTest` — 20
тестов. Внутри широкой карточки силуэт стоит слева (до 112 px), название и калибр — справа, галочка
выбора — в правом верхнем углу.

### Итоги раунда
Отдельного экрана нет (он удалён как дубль Таба). Когда сервер публикует `resultsVisible`, доска
показывается сама, а над ней рисуется строка `MATCH OVER` и счёт в цветах команд. Игрок с наибольшим
числом убийств получает бейдж `MVP` слева от своей колонки K/D/A. Своя строка помечена префиксом `(You)`/`(Вы)` (цвет `DIM`, как у заголовков) и никогда не заливается
фоном; вертикальных цветных полос нет ни у названий команд, ни у строки игрока; сетка доски: поля 10/12 px, зазор «команда → шапка» 8 px,
остальные зазоры 4 px, шаг строк 12 px.

### Килфид
Иконка оружия обрезается по непрозрачным пикселям текстуры (`cropOf` в `ArenaClient`): у PNG TaCZ/SBW широкие
прозрачные поля, из-за которых раньше перед силуэтом появлялся лишний зазор. Плашка 16 px с 8 px по бокам,
зазор между сегментами 6 px, текст центрирован 4/4.
Ручная отрисовка, CS-стиль: новые сверху, максимум 5 строк, жизнь 7.5 с, затухание ~0.9 с. Имя убийцы и
жертвы — в цветах команд, между ними иконка оружия (SBW `GunItem#getGunIcon`, иначе TaCZ
`GunDisplayInstance#getHUDTexture()` → `getSlotTexture()`, иначе иконка предмета, иначе `[Имя]`), перед
жертвой — маркер хедшота (лицо скелета из ванильной текстуры). Иконки затухают через per-vertex alpha:
`blit`/`renderItem` применяют цвет при flush, поэтому для иконок свой RenderType.

### Счёт/таймер и Таб
Общий слой `client/ui/`: `HudPalette` (цвета) и `HudPanel` (плоская заливка со сбросом цвета шейдера,
L-скобки, hairline, акцентные полосы). Счёт — панель 180×28 без уголков и подписей: два блока с числом, таймер тем же кеглем, полосы команд
по низу. Верх доски Таба считается от `hudScale`, иначе полоса накрывает её при масштабе 2. Таб — панель со скобками, две колонки, заголовки `PLAYER` / `K / D / A`, чередование строк и
подсветка своей строки. Все строки — ключи `upgearsarena.hud.*` в обоих языковых файлах.

Осталось: серверные сообщения `MatchState` (старт матча, выбранный комплект, причины смерти) всё ещё
русские литералы — для перевода нужны ключи в payload. `HitFeedback` приходит пакетом от сервера
(только атакующему), рисует четыре штриха у прицела и играет ванильные звуки; тайминги в
`HitFeedbackState` (кулдаун 40 мс, килл не глушится).

---

## 6. Известные ограничения и TODO

- `renderItem` в килфиде не затухает (архитектурное ограничение `renderItem`); в матчах не используется —
  только TaCZ/SBW.
- Иконка транспорта SBW (`VehicleEntity#getVehicleIcon()`) не реализована (нужно поле в payload).
- GameTest не добавлен (нужны бинарные NBT-структуры).
- Персистентность `ArenaSpawnData` проверена только кодом/тестами, не в живой игре.
- Экран настроек (вместо правки TOML руками) не сделан.
- HUD-редактор перетаскиванием не сделан.
- Tab-таблица и экран результатов пока нарисованы вручную, не переносились на новый экранный подход.

---

## 7. Проверка в игре

```
/arena join blue
/arena join red
/arena start
/arena status
/arena debug loadout 30      # открыть пикер на 30 с
/arena debug hit             # hit marker
/arena debug hit true true   # хедшот + убийство
/arena debug killfeed        # строка килфида
/arena debug killfeed ZimBazo Bob "AK-47" true
/arena debug hud             # превью счёта
```

Что смотреть: панель по центру и аккуратные скобки; табы переключаются мышью и `↑/↓`; карточки по две в
ряд, без пустот по краям; силуэты не наезжают на текст; длинные названия обрезаны с `...`; скролл колесом
и `PageUp/PageDown`; `Enter`/ЛКМ выдают оружие; ESC закрывает меню для текущего окна; прицеливание и
стрельба TaCZ работают вне панели; после респавна меню открывается снова.

---

## 8. Грабли, уже проверенные на практике

- `PoseStack` в 1.21.1 — `com.mojang.blaze3d.vertex.PoseStack`, методы `pushPose/popPose/translate/scale`.
- `AbstractTexture` **не имеет** ширины/высоты: размер PNG читаем через
  `getResourceManager().getResource()` → `Resource.open()` → `NativeImage.read()`.
- Разные `RenderType` батчатся раздельно: после своего quad'а нужен `graphics.flush()`, иначе спрайт может
  лечь поверх текста независимо от порядка вызовов.
- Другая мода может оставить шейдер тонированным: перед своими заливками ставим
  `RenderSystem.setShaderColor(1,1,1,1)`.
- Координаты мыши в `Screen` — GUI-пиксели, как и у `graphics.fill`; `mouseHandler.xpos()` — пиксели окна.
- При открытом экране `KeyMapping` не срабатывают (клики не накапливаются): нужен `keyPressed`.
- В HUD-режиме курсор захвачен — hover/колесо физически невозможны, поэтому пикер это `Screen`.
- Полупрозрачная панель просвечивает HUD TaCZ (счётчик патронов) — держим фон плотным.
- Спавн-защита: позиция пишется после телепорта, плюс 20 тиков «settle», иначе падение с спавн-оффсета
  считается движением и меню закрывается сразу.

---

## 9. Лицензии и заимствования

- Мод читает чужие текстуры во время работы (иконки TaCZ/SBW, лицо скелета) — ничего не перепаковывается.
- Идеи из **TACZ: Modern Hud** (LGPL-3.0) использованы как идеи, код не копировался: серверные сигналы
  попаданий, свой масштаб HUD, плоские панели со скобками, сброс цвета шейдера. Порт того мода целиком
  не делался осознанно (см. `PLAN.md`).
- LDLib2 (LGPL-3.0) был внешней зависимостью и **удалён**: он давал неустранимые баги раскладки, а меню
  оказалось проще нарисовать самому.

---

## 10. Эталон для сверки: TACZ Modern Hud

Мод-референс по HUD и боевой обратной связи. **Только для чтения и сверки идей.**

```bash
git clone --depth 1 https://github.com/AquaticShelter/TACModernHud.git /tmp/tacz-modern-hud
```

- Лицензия **LGPL-3.0**: код копировать нельзя, порт отклонён осознанно (см. `PLAN.md`). Своя реализация
  по мотивам — можно, с пометкой в `PLAN.md`, что именно взято.
- Это **Forge 1.20.1**: `IGuiOverlay` + `RegisterGuiOverlaysEvent`, `SimpleChannel`, `ForgeConfigSpec`,
  `DistExecutor`. В нашем NeoForge 1.21.1 всё иначе (`RegisterGuiLayersEvent`, `CustomPacketPayload`,
  `ModConfigSpec`, `FMLEnvironment.dist`) — читать с поправкой на API, а не копировать вызовы.
- Это HUD-мод, **логики матча там нет**: ни команд, ни спавнов, ни килфида, ни выбора комплекта. Сверять
  имеет смысл только визуал и обратную связь.

Что смотреть (файл → чему учит):

| Файл в `src/main/java/cc/xypp/modernhud/` | Урок |
|---|---|
| `client/HudPanel.java` | плоская заливка с прозрачностью, скобки `CORNERS`/`FULL`/`DOTS`, обязательный сброс `RenderSystem` цвета шейдера перед заливкой |
| `config/ElementStyle.java` | какие ручки выносить в конфиг: цвет, прозрачность, стиль и длина скобок, `outset`, `fadeInMs`/`fadeOutMs` |
| `client/HudScale.java` | масштабирование HUD вокруг якоря (у нас идея уже реализована в `client/HudScale.java`) |
| `client/HudBatch.java` | батчинг GUI-квадов через `GuiGraphics.drawManaged` |
| `client/PixelDraw.java`, `client/SoftDraw.java` | примитивы: линии, рамки, скругления — что стоит завести у себя |
| `client/Ease.java`, `client/EasedAnimator.java` | кривые и простые аниматоры для появления/исчезновения |
| `client/HitIndicatorEntry.java`, `client/HitIndicatorType.java`, `client/ClientHitIndicatorEvents.java`, `network/AddHitIndicatorPacket.java` | как сервер сообщает попадание и как клиент это рисует (у нас: `ArenaPayloads.HitFeedback` + `HitFeedbackState`) |
| `client/gui/HudEditorScreen.java` | экран перетаскивания HUD-элементов (у нас не сделано) |
| `client/compat/TaczCompat.java` | как аккуратно выключать чужой HUD (рефлексия, без жёсткой зависимости) |
| `config/*.java` | как раскладывать клиентские настройки по файлам и группам |

Правило: сверяться с эталоном — да; копировать файлы, классы и структуру пакетов — нет.

## 11. История решений (git)

```
db1519e Replace the loadout picker with a hand-drawn screen; drop LDLib2
0f968bc Server-authoritative combat feedback, HUD scale and client config
d2bffa8 Size the loadout panel in pixels
4cb7de3 Loadout picker as a screen: real cursor, wheel and clicks
423b272 Fix loadout panel styling and gun silhouettes
7078aaa Loadout picker on LDLib2, kill feed, and spawn protection fixes
045b7ca Initial UpGears Arena mod
```

---

## 12. Как работать (и как не сломать)

- Одна задача — одна проверяемая правка; после неё `./gradlew build`.
- Чистую логику (модели, тайминги, геометрию) держать без Minecraft-импортов и покрывать тестами — так
  уже сделано для `LoadoutSession`, `LoadoutLayout`, `KillFeedState`, `HitFeedbackState`, `PlayerStats`,
  `ArenaSpawnData`.
- Не трогать чужие файлы «попутно»: в этом проекте параллельно работали несколько агентов, и конфликт
  правок в одном файле — главный источник поломок.
- После правок UI всегда проверять: панель не выходит за экран, текст не наезжает, скролл клампится,
  координаты клика совпадают с нарисованными прямоугольниками (за это отвечает `LoadoutLayout`).
