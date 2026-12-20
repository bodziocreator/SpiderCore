# Web Shooter z Blockbench

Paczka jest przeznaczona dla Minecraft Java 1.21.6, format 63. Paczka zawiera model rękawicy Web Shooter. Do podmiany rękawicy wystarczy eksport modelu i tekstur. Zachowaj kopię projektu Blockbench poza katalogiem paczki.

## 1. Utwórz projekt

1. W Blockbench wybierz **File → New → Java Block/Item**.
2. Nazwij projekt `web_shooter`. Zapisz plik roboczy `.bbmodel` osobno.
3. W Aseprite wyeksportuj główną teksturę jako `web_shooter.png`. W nazwach używaj małych liter bez spacji.
4. Umieść PNG w `resource-pack/assets/spidercore/textures/item/`. Zaimportuj go do Blockbench i przypisz do ścian modelu. Dodatkowe PNG mogą leżeć obok.

## 2. Dopasuj widoki

W zakładce **Display** ustaw obrót, przesunięcie i skalę dla potrzebnych widoków.

| Widok | Nazwy w eksporcie |
|---|---|
| Pierwsza osoba | `firstperson_righthand`, `firstperson_lefthand` |
| Trzecia osoba | `thirdperson_righthand`, `thirdperson_lefthand` |
| Ekwipunek, ziemia, ramka | `gui`, `ground`, `fixed` |

Paczka wyświetla przedmiot trzymany w ręce. Nie zmienia modelu ramienia postaci. Budowanie ZIP-a zachowuje ustawienia Display z eksportu.

## 3. Wyeksportuj model

Wybierz **File → Export → Export Block/Item Model**. Zapisz plik jako `web_shooter.json` w katalogu **models/item**. Zastąp tylko plik modelu po zachowaniu kopii.

```text
resource-pack/
  pack.mcmeta
  assets/spidercore/
    items/web_shooter.json          ← definicja przedmiotu, zostaw bez zmian
    models/item/web_shooter.json    ← eksport z Blockbench
    textures/item/web_shooter.png   ← twoja tekstura
```

Otwórz wyeksportowany JSON w edytorze tekstu. W sekcji `textures` sprawdź nazwy zasobów. Przykład fragmentu modelu:

```json
{
  "textures": {
    "0": "spidercore:item/web_shooter",
    "particle": "spidercore:item/web_shooter"
  }
}
```

Zachowaj własne klucze z eksportu, np. `0` dla ścian z `#0`. Zmieniaj tylko ścieżki. Identyfikator nie zawiera `textures/`, rozszerzenia `.png` ani ścieżki dyskowej. Dla drugiego pliku `detale.png` użyj `spidercore:item/detale`. Nie zastępuj całego eksportu powyższym fragmentem.

## 4. Zbuduj i włącz paczkę

W PowerShell w katalogu projektu wykonaj:

```powershell
.\gradlew.bat resourcePack
```

Zadanie sprawdza metadane, JSON i lokalne ścieżki tekstur. Nie wymaga kompilowania pluginu. Zasoby `minecraft:` dostarcza gra.

1. Skopiuj `build/distributions/SpiderCore-resource-pack-1.0.0-beta.1.zip` do `.minecraft/resourcepacks/`. Nie rozpakowuj ZIP-a.
2. W opcjach gry włącz paczkę i ustaw ją przed innymi paczkami modyfikującymi ten sam przedmiot. Po podmianie ZIP-a przeładuj zasoby klawiszami **F3 + T**.
3. Sprawdź dotychczasowy Web Shooter lub poproś operatora o `/spider give NazwaGracza`. Obejrzyj obie ręce, widok F5, ekwipunek, przedmiot na ziemi i ramkę.
4. Dla porównania weź zwykłą marchewkę na patyku. Powinna zachować wygląd Minecrafta.

## Gdy coś wygląda źle

- **Missing Model** — sprawdź, czy `pack.mcmeta` i `assets/` są w głównym katalogu ZIP-a. Definicja `spidercore:web_shooter` powinna wskazywać na `spidercore:item/web_shooter`.
- **Missing Texture** — sprawdź wielkość liter, nazwy PNG i powiązania `#0`, `#1` z kluczami w `textures`. W `.minecraft/logs/latest.log` wyszukaj `spidercore`.
- **Widać poprzedni model** — sprawdź, czy wyeksportowano model do `models/item/` i skopiowano najnowszy ZIP.
- **Rękawica przesunięta** — popraw odpowiedni widok Display, ponów eksport i budowę ZIP-a.
