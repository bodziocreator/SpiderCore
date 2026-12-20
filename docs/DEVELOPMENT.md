# Przewodnik po kodzie

Źródła znajdują się w [pl.majkel.spidercore](../src/main/java/pl/majkel/spidercore/). Projekt używa Javy 21, Gradle Kotlin DSL i Paper API 1.21.6 jako zależności `compileOnly`.

## Uruchomienie

Paper odczytuje [plugin.yml](../src/main/resources/plugin.yml) i wywołuje `SpiderCorePlugin.onEnable()`. Klasa główna łączy serwisy i rejestruje moduły. W pakiecie `core` rejestr `ModuleRegistry` pilnuje zależności i kolejności uruchamiania. Po błędzie lub wyłączeniu zwalnia moduły w odwrotnej kolejności.

## Gdzie wprowadzać zmiany

| Pakiet | Odpowiedzialność |
|---|---|
| `command` | `SpiderCommand` obsługuje argumenty, dostęp i podpowiedzi. |
| `item` | `WebShooterFactory` nadaje nazwę, opis i klucz modelu. `ItemIdentityService` zapisuje i sprawdza identyfikator oraz wersję w PDC. |
| `web` | `WebShooterListener` rozdziela interakcje. `WebRayTracer` wybiera powierzchnię, a `WebVisualService` rozdziela budżet cząsteczek. |
| `physics` | `SwingControl` oblicza sterowanie, `SwingPhysics` ogranicza ruch liną. Obliczenia na `Vec3` są niezależne od Paper. |
| `movement` | `SwingController` prowadzi cykl ruchu. `SwingSession` przechowuje stan liny. `SwingFlightGuard` odpowiada za tymczasowe uprawnienie do lotu. |
| `web.zip` | `WebZipService` zatwierdza cel i zdarzenie startu. `WebZipController` prowadzi sesję. `WebZipPhysics` odpowiada za dojazd, `PointLaunchPhysics` za wybicie. |
| `movement.crawl` | `WallCrawlService` obsługuje wspinanie, bieg i dach. `SurfaceFrame` opisuje lokalne osie, `SurfaceTransitionSolver` przejścia, `LedgeProbe` sprawdza krawędź także dla Zip. |
| `web.bind` | `WebBindService` wybiera cel według polityki i zarządza unieruchomieniem razem z `WebBindSessionManager`. |
| `ability` | Podpakiety `powers`, `strength` i `agility` rozdzielają preferencje, walkę i atrybuty. |

## Jeden właściciel ruchu

`MovementModeManager` przypisuje UUID do Swing, Zip lub Crawl. Brak wpisu oznacza IDLE. Przed przejęciem sprawdź nowy cel. `claim` wywołuje zakończenie innego aktywnego trybu. `release` zwalnia tylko wskazany tryb. Bieg po ścianie jest częścią Crawl.

`MovementInput` łączy zmiany z `PlayerInputEvent` z bieżącym stanem przycisków. `begin` ustala stan początkowy. `take` przekazuje migawkę i zużywa zbocza. Trzymana Spacja nie powinna stać się kolejnym wybiciem przy zmianie trybu.

Na początku ticka Agility zapamiętuje zajęte tryby. `SwingController.onTick` aktualizuje Swing i Zip, przeplatając ich pierwszeństwo do budżetu grafiki, następnie Crawl. Po tej fazie Agility sprawdza, czy może sterować graczem w powietrzu. Nie dodawaj osobnego zadania na gracza.

## Konfiguracja i dane

- `config/ConfigManager` czyta YAML, waliduje zakresy i publikuje spójny obiekt `Settings`. W cyklu ruchu używaj typowanych ustawień.
- [abilities.yml](../src/main/resources/abilities.yml) ma `dynamic-version: 2`. Migracja przy starcie zachowuje kopię. Wartości równe dawnym domyślnym mogą zostać zaktualizowane.
- `player/PlayerLifecycle` obsługuje wejście i wyjście. `PlayerStateService` pilnuje bieżącej sesji i wersji zapisów.
- `data/SqlitePlayerRepository` korzysta z dedykowanego wątku SQLite. Baza to `plugins/SpiderCore/profiles.sqlite`. Do kolejki przekazuj UUID i niezmienne dane. Operacje świata pozostaw na głównym wątku.

## Dodawanie zdolności

1. Wybierz istniejący pakiet funkcjonalny. Oddziel obliczenia od zdarzeń Paper i efektów.
2. Dodaj parametry w zasobach i ich walidację w `ConfigManager`. Przy zmianie starych ustawień uwzględnij migrację.
3. Użyj istniejącego wejścia i uprawnień. Dla ruchu określ właściciela, priorytet przejęcia i warunki zakończenia.
4. Zapewnij sprzątanie po śmierci, teleportacji, wyjściu i wyłączeniu. Przywracaj wyłącznie stan zmieniony przez plugin.
5. Podepnij serwis w `SpiderCorePlugin`. Zaktualizuj opis sterowania i sprawdź współpracę z istniejącymi zdolnościami.
