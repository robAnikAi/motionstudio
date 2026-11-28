# MotionStudio

Нативный редактор motion-графики для **Android** и **Windows**. Android-версия написана на Kotlin (без WebView,
рендер на `Canvas`), ПК-версия — на C# и Avalonia. Обе платформы используют один и тот же формат проекта JSON и
нативный рендерер, поэтому кадр в превью совпадает с кадром в готовом файле.

Версия: **2.0.0-build** — звук, папка проекта и 3D-сцена.

![Главный экран](https://github.com/robAnikAi/motionstudio/releases/download/v2.0.0-build/01-home.png)

## Возможности

- **Слои**: текст, прямоугольник, круг, линия, треугольник, частицы, группы, картинки, звук,
  3D-куб, 3D-сфера, 3D-плоскость и 3D-камера.
- **Папка проекта**: звуки и картинки копируются внутрь проекта и лежат во вкладке «Медиа»; один и тот же файл
  можно поставить на таймлайн сколько угодно раз.
- **Звук**: звуковой слой с громкостью и плавным входом/выходом, зелёная дорожка на таймлайне.
  В MP4 звук микшируется вместе с видео (`atrim` / `afade` / `adelay` / `amix`), на Android слышен и в превью.
- **3D**: 3D-объекты и 3D-камера живут на том же таймлайне, что и плоские слои — можно начать в 2D,
  добавить 3D-объект, увести камеру и вернуться в 2D. Позиция, глубина Z, повороты по трём осям и угол
  обзора анимируются ключами; свет и перспектива считаются в нативном софтверном рендерере.
- **Порядок слоёв**: стрелки ↑/↓ прямо в списке (и в меню слоя) двигают слой вперёд и назад.
- **Разрешение фиксируется при создании проекта**: ни в редакторе, ни при экспорте его нельзя изменить.
- **Экспорт**: диапазон «с какой по какую секунду», FPS и кодек; размер кадра всегда равен разрешению проекта.
- **Keyframe-анимация**: позиция, размер, поворот, масштаб, прозрачность, цвет, трекинг, интерлиньяж, свечение,
  обрезка линии, скорость частиц, а для 3D — Z и повороты по осям. Двадцать кривых easing (Cubic, Expo, Back, Elastic, Bounce…).
- **Таймлайн**: дорожки по слоям, отдельные дорожки свойств, ромбы ключей, перетаскиваемый плейхед, привязка времени
  ключа по тапу.
- **Инспектор**: слайдеры для чисел, палитра и HEX для цветов, кнопка ◆ — поставить/снять ключ в текущей позиции.
  Если у свойства уже есть дорожка, изменение значения пишется в ключ.
- **Сцена**: формат кадра (16:9, 9:16, 1:1, 4:3) выбирается при создании, длительность, FPS, цвет или градиент фона.
- **Шаблоны**: Neon Intro, Kinetic Type, Product Card, Vertical Story, Lower Third — всё остаётся редактируемым.
- **Файлы**: автосохранение, дублирование, переименование, экспорт и импорт `.json`.
- **Экспорт видео**: каждый кадр рисуется в точной временной точке и уходит в FFmpeg (H.264 / H.265).
  На Android — `Download/MotionStudio`, на ПК — `Видео\MotionStudio`.
- **Понятные диалоги**: вместо списков строк — плитки с миниатюрами того, что вы добавляете.
- Тёмная тема с градиентным акцентом и собственная иконка.

## Скриншоты

| Редактор | Таймлайн и свойства |
| --- | --- |
| ![Редактор](https://github.com/robAnikAi/motionstudio/releases/download/v2.0.0-build/02-editor.png) | ![Таймлайн](https://github.com/robAnikAi/motionstudio/releases/download/v2.0.0-build/03-timeline.png) |

Скриншоты сняты с настоящей ПК-сборки: окно рендерится в headless-режиме (`MotionStudio.exe --shot <папка>`) тем же
кодом, что и на экране.

## Скачать

Все файлы — в разделе [Releases](https://github.com/robAnikAi/motionstudio/releases/latest):

| Файл | Платформа | Примечание |
| --- | --- | --- |
| `MotionStudio-2.0.0-build.apk` | Android 10+ (arm64-v8a) | debug-подпись, устанавливается вручную |
| `MotionStudio-2.0.0-win64.zip` | Windows 10/11 x64 | portable: `MotionStudio.exe` + `ffmpeg.exe`, без установки |

Сборка 2.0.0-build опубликована в [Releases](https://github.com/robAnikAi/motionstudio/releases/tag/v2.0.0-build), копии файлов — в `dist/`
(`MotionStudio-2.0.0-build.apk`, `MotionStudio-2.0.0-win64.zip`). В [Releases](https://github.com/robAnikAi/motionstudio/releases)
также доступна версия 1.0.0-build.

### Android

1. Скачайте APK на телефон и откройте его.
2. Разрешите установку из неизвестных источников для файлового менеджера.
3. Готовые видео ищутся в `Download/MotionStudio` (нужен доступ «Ко всем файлам» для записи в общую папку;
   без него файл уйдёт в папку приложения).

### Windows

1. Распакуйте архив **целиком** — `ffmpeg.exe` должен лежать рядом с `MotionStudio.exe`.
2. Запустите `MotionStudio.exe`. SmartScreen: «Подробнее» → «Выполнить в любом случае» (файл не подписан
   сертификатом).
3. Проекты: `%APPDATA%\MotionStudio\projects`, видео: `Видео\MotionStudio`.

Если убрать `ffmpeg.exe`, редактор продолжит работать, но экспорт сохранит последовательность PNG-кадров вместо MP4.

## Формат проекта

Один и тот же файл открывается на телефоне и на ПК:

```json
{
  "format": "motionstudio-project",
  "version": 1,
  "scene": {
    "name": "Neon Intro",
    "width": 1920,
    "height": 1080,
    "duration": 8,
    "fps": 60,
    "background": "#05070F",
    "backgroundGradient": { "type": "linear", "angle": 120,
      "stops": [{ "c": "#05070F", "o": 0 }, { "c": "#0B1430", "o": 0.5 }] },
    "layers": [
      {
        "id": "L...", "type": "text", "name": "Title",
        "x": 960, "y": 470, "w": 993, "h": 268, "fontSize": 168,
        "text": "MOTION", "fill": "#FFFFFF", "letterSpacing": 14, "glowSize": 48,
        "tracks": {
          "opacity": [
            { "t": 0.5, "v": 0, "easing": "easeOutExpo" },
            { "t": 1.5, "v": 1, "easing": "easeOutExpo" }
          ]
        }
      }
    ]
  }
}
```

Ключи `tracks` — имя свойства → массив ключей `{ t, v, easing }`. Цветовые дорожки хранят в `v` строку цвета
(`#RRGGBB` или `rgba(...)`) и интерполируются в RGBA.

## Архитектура

```
android/                                  Android-приложение (Kotlin, без WebView)
  app/src/main/java/com/motionstudio/app/
    MainActivity.kt                       список проектов, шаблоны, импорт JSON
    EditorActivity.kt                     редактор: слой, инспектор, таймлайн, плейбек
    model/Model.kt                        сцена, слои, ассеты, ключи, easing, цвета, JSON
    data/MediaLibrary.kt                  папка проекта: файлы звуков и картинок, кэш битмапов
    data/ProjectStore.kt                  JSON-проекты, импорт медиа, копирование проекта
    render/SceneRenderer.kt               отрисовка сцены на Canvas (превью, миниатюры, кадры экспорта)
    render/Scene3D.kt                     софтверный 3D: камера, перспектива, painter's algorithm
    ui/StageView.kt                       интерактивная сцена (выбор и перетаскивание слоёв)
    ui/TimelineView.kt                    таймлайн на Canvas
    ui/Ui.kt, ui/ExportController.kt      тема, диалоги, поток экспорта
    FfmpegVideoRenderer.kt                кадры → FFmpeg (image2pipe), выбор рабочего кодировщика
    ExportSink.kt                         сохранение в Download/MotionStudio

pc/MotionStudio.Desktop/                  ПК-приложение (C#, .NET 8, Avalonia 11)
  Model/Model.cs                          тот же модель-слой, ассеты и JSON
  Render/ScenePainter.cs                  отрисовка сцены средствами Avalonia
  Render/Scene3D.cs                       тот же софтверный 3D-рендерер
  Render/MediaStore.cs                    папка проекта, кэш картинок, длительность звука
  UI/HomeView.cs, UI/EditorView.cs        проекты и редактор
  UI/StageControl.cs, TimelineControl.cs  сцена и таймлайн
  Export/ExportWindow.cs                  рендер кадров → FFmpeg (или PNG-последовательность)
  Program.cs                              запуск, `--shot` (headless-скриншоты), `--render` (кадр в PNG)
```

Рендер детерминирован: превью, миниатюры и экспорт используют один класс рендерера и один и тот же код времени.

## Сборка из исходников

Android (нужны JDK 17 и Android SDK 34):

```bash
cd android
JAVA_HOME=/path/to/jdk-17 ./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Windows (нужен .NET SDK 8; сборка возможна и с Linux):

```bash
cd pc/MotionStudio.Desktop
dotnet publish -c Release -r win-x64 --self-contained true \
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true \
  -o ../../dist/pc/MotionStudio-2.0.0-win64
```

Headless-скриншоты и кадр сцены (работает без дисплея):

```bash
dotnet run -c Release -- --shot shots          # 01-home.png, 02-editor.png, 03-timeline.png
dotnet run -c Release -- --render project.json frame.png 2.4
```

## Что проверено, а что нет

Проверено:

- APK собирается Gradle 8.7 / AGP 8.5.2 / Kotlin 1.9.24, `minSdk 29`, `targetSdk 34`; внутри — нативный код,
  ресурсы и библиотека FFmpeg.
- ПК-сборка собирается `dotnet publish` (self-contained, single-file, win-x64), `MotionStudio.exe` — `PE32+ GUI x86-64`.
- Рендерер и весь интерфейс ПК-версии отрисованы headless-режимом без дисплея: скриншоты выше — реальный вывод.
- Шаблоны, keyframe-сэмплинг, JSON-сериализация прогонялись через `--render` / `--shot`.
- 3D-рендерер и слой картинки проверены покадровым рендером (`--render`) — куб, сфера, плоскость, свет и
  перспектива рисуются как ожидалось; слои без медиа показывают рамку-заглушку.
- Сборка звука в MP4 проверена на уровне аргументов FFmpeg (`-filter_complex` с `atrim`/`afade`/`adelay`/`amix`);
  в этой среде Linux-сборки FFmpeg нет, поэтому сам микс не проигрывался.

Не проверено (в этой среде нет устройства и Windows):

- установка APK на реальный телефон и экспорт видео на нём;
- запуск `MotionStudio.exe` и экспорт MP4 на Windows.

## Лицензия

Приватный проект, все права принадлежат автору.
