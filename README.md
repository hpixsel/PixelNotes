<div align="center">

# PixelNotes

**Zeszyt do matematyki, odręcznych obliczeń i powtórek.**

Android z rysikiem · Windows · Linux

[![Build and test](https://github.com/hpixsel/PixelNotes/actions/workflows/build.yml/badge.svg)](https://github.com/hpixsel/PixelNotes/actions/workflows/build.yml)
[![GitHub Release](https://img.shields.io/github/v/release/hpixsel/PixelNotes?color=91e5c1)](https://github.com/hpixsel/PixelNotes/releases/latest)

[Pobierz aplikację](https://github.com/hpixsel/PixelNotes/releases/latest) · [Pierwsza sesja](docs/TESTING.md) · [Zgłoś problem](https://github.com/hpixsel/PixelNotes/issues)

<img src="docs/screens/math.png" width="32%" alt="Rachunki i wykres obszaru dopuszczalnego na jednej stronie"> <img src="docs/screens/axes.png" width="32%" alt="Konfiguracja zakresu i podziałki osi XY"> <img src="docs/screens/logic.png" width="32%" alt="Tabela prawdy dla alternatywy wykluczającej">

<sub>Zrzuty z Galaxy Tab S9 FE+ z przykładowymi zeszytami dołączonymi do aplikacji.</sub>

</div>

## Od zadania do powtórki

Przytrzymaj ikonę na górnym pasku, żeby wyświetlić nazwę funkcji. Na komputerze najedź na nią kursorem.

1. **Napisz rozwiązanie.** Wybierz pióro z naciskiem, cienkopis o stałej szerokości, ołówek albo pędzel. Dotknij liczby obok próbek grubości, żeby ustawić rozmiar, krycie i wygładzanie. Paleta zawiera 36 kolorów i własne odcienie RGB lub HEX. Pod gwiazdką zapiszesz do sześciu ulubionych pisaków na urządzeniu. Gumka usuwa całe linie albo, w trybie „Obszar”, tylko fragment pod końcówką rysika. Okrąg pokazuje zasięg gumki, także gdy rysik wisi nad ekranem. Żeby szybko coś usunąć, zamaż to piórem zygzakiem. Funkcję wyłączysz ikoną miotełki przy piórze. Zakreślacz zawsze leży pod pismem. Grubości, krycie i tryby narzędzi zostają zapamiętane po zamknięciu aplikacji.
2. **Wstaw wykres obok obliczeń.** Przeciągnij po kartce narzędziem XY. Podziałkę osi oraz liczbę kolumn i wierszy tabeli zmieniasz przyciskami − i + na górnym pasku. Ponowne dotknięcie ikony otwiera pełne ustawienia. Przy włączonej kratce osie trafiają w tło, jedna jednostka to dwie kratki, a zakres rośnie razem z ramką. Na zaznaczonych osiach przeciągnij kółko w punkcie przecięcia, żeby przesunąć początek układu, albo kropkę na pierwszej kresce osi, żeby zmienić skalę. Przyciągaj odcinki do siatki, zaznacz obszar wielokątem i podpisz wynik.
3. **Ułóż elementy na stronie.** Z menu strony wstaw obraz obok notatek. Stuknij palcem kształt, obraz, wykres albo tabelę w dowolnym narzędziu, żeby go zaznaczyć i edytować palcem. Pismo, zakreślenia i tekst palcem się nie zaznaczają. Stuknięcie w pustą kartkę przywraca poprzednie narzędzie. W trybie „Zaznacz” stuknij obiekt, zahacz ramką o kilka obiektów albo włącz „Wybierz wiele”, wskaż elementy po kolei i zatwierdź haczykiem. Przeciągnij środek, żeby przesunąć grupę, narożnik, żeby zmienić rozmiar, lub okrągły uchwyt, żeby ją obrócić. Menu „Przekształć” pozwala też odbijać i wyśrodkować zaznaczenie. Ikona kadrowania przy zaznaczonym zdjęciu pozwala je przyciąć. Do przewijania w trybie zaznaczania użyj dwóch palców.
4. **Trzymaj przedmiot w jednym zeszycie.** Zakładki na dolnym pasku, np. Wykłady i Ćwiczenia, mają własne strony i numerację. Strony przewijasz w sposób ciągły, jedna pod drugą. Dwoma palcami przybliżasz do 600% albo oddalasz do 50%, a strzałki i licznik służą do szybkiego skoku. Zeszyt i każda zakładka otwierają się na ostatnio oglądanej stronie. Nową stronę dodasz przyciskiem albo przeciągając kartkę w górę na końcu zakładki.
5. **Cofaj bez szukania.** Cofanie obejmuje cały zeszyt. Przewija do strony, na której była zmiana, i na chwilę podświetla zmienione miejsce. Usunięcie strony albo zeszytu cofniesz z komunikatu na dole ekranu. Na komputerze działają skróty Ctrl+Z, Ctrl+Y, Ctrl+A, Ctrl+D, Delete, Esc i PageUp/PageDown. Kółko myszy przewija strony, a z Ctrl przybliża.
6. **Przenieś zeszyt na komputer.** Połącz urządzenia w sieci lokalnej albo wyeksportuj bibliotekę do pliku. Zaznaczenie możesz przekazać agentowi do sprawdzenia i wczytać wynik z Markdown.

## Instalacja i aktualizacje

W [GitHub Releases](https://github.com/hpixsel/PixelNotes/releases/latest) wybierz plik dla swojego systemu. Wydanie **0.3.12 jest wersją testową**. Zacznij od przykładowych zeszytów i zachowaj kopie oryginalnych materiałów.

| System | Pakiet | Instalacja |
|---|---|---|
| Android 9+ | APK | Otwórz podpisany pakiet. Do pisania potrzebny jest rysik lub mysz. |
| Windows x64 | MSI | Uruchom instalator. Pakiet zawiera środowisko Java. |
| Ubuntu / Debian x64 | DEB | W katalogu pobierania uruchom `sudo apt install ./PixelNotes-0.3.12.deb`. |

**Ustawienia → Sprawdź aktualizacje na GitHubie** odczytuje najnowsze wydanie i proponuje pobranie odpowiedniego instalatora. Instalację potwierdzasz w systemie. Przed aktualizacją wyeksportuj bibliotekę. Zachowaj zainstalowaną aplikację podczas aktualizacji APK.

## Pliki i synchronizacja

- Biblioteka działa offline. Na komputerze dane są w `~/.pixelnotes`, na Androidzie w prywatnym katalogu aplikacji. Odinstalowanie aplikacji na tablecie usuwa jej lokalne dane.
- Wybierz synchronizację w bibliotece obu urządzeń. Przepisz adres i jednorazowy kod z komputera na tablet. Kliknij **Nasłuchuj**, następnie **Połącz**. Wymiana obejmuje całą bibliotekę wraz z koszem i oryginałami PDF. Obie strony muszą mieć wersję 0.2 lub nowszą. Równoczesne edycje tworzą osobne kopie zeszytu.
- Transfer w LAN używa AES-GCM. Dane na dysku i eksporty są jawne. Kopię zapasową .pixelnotes przechowuj osobno. Opcja odzyskiwania tworzy nowe zeszyty, dzięki czemu możesz wrócić do wcześniejszego stanu.
- **Ustawienia → Importuj PDF jako zeszyt** zachowuje oryginalny plik i renderuje strony na bieżąco, więc podręcznik ma pełną jakość. PDF wstawiony z menu strony staje się obrazami stron, maksymalnie 80 na raz. Adnotacje pozostają edytowalne.
- Każdy zeszyt jest zapisywany w osobnym pliku, z poprzednią wersją obok. Notatki bez PDF-ów mogą zajmować łącznie do 160 MiB. Skala osi i położenie narysowanych obiektów są niezależne.
- Zeszyty z Samsung Notes można przenieść z pismem odręcznym jako edytowalnymi kreskami. Opis znajdziesz w [docs/TESTING.md](docs/TESTING.md#samsung-notes).

<a id="ai"></a>
## Claude Code i Codex

Panel ✨ zapisuje ZIP zawierający PNG, JSON z obiektami i instrukcję dla agenta. Bez zaznaczenia eksportujesz całą stronę. Zaznaczone obiekty są eksportowane w całości. Sprawdź zawartość przed udostępnieniem, również fragmenty poza widokiem. Model może przetwarzać dane w chmurze.

**Wariant plikowy** — rozpakuj ZIP, wskaż agentowi katalog i poproś o przygotowanie powtórki zgodnie z README.txt. Otwórz wynik .md w panelu powtórek. Import zastępuje poprzednią powtórkę w zeszycie.

**Wariant MCP** — pobierz [pixelnotes_mcp.py](tools/pixelnotes_mcp.py) i zainstaluj [uv](https://docs.astral.sh/uv/). W kliencie MCP skonfiguruj proces stdio, podając bezwzględne ścieżki do skryptu i jednego wybranego ZIP. Przykład dla Codex w config.toml:

```toml
[mcp_servers.pixelnotes]
command = "uv"
args = ["run", "/path/to/pixelnotes_mcp.py", "/path/to/PixelNotes-AI-1.zip"]
```

Dla Claude Code użyj `claude mcp add --transport stdio pixelnotes -- uv run /path/to/pixelnotes_mcp.py /path/to/PixelNotes-AI-1.zip`. Po zmianie paczki uruchom serwer ponownie.

Serwer udostępnia `page_image`, `page_objects`, `source_info` i `save_review`. Zapisuje nowy plik .review.md obok ZIP. Uprawnienia do pozostałych narzędzi agenta konfigurujesz oddzielnie.

## Budowanie

Wymagane są JDK 21, Android SDK 35 i zmienna ANDROID_HOME lub wpis sdk.dir w local.properties. Na Windows użyj gradlew.bat. Instalatory buduje się na odpowiednim systemie.

```sh
./gradlew :desktop:run
./gradlew :desktop:test :android:assembleDebug
./gradlew :desktop:packageMsi     # Windows
./gradlew :desktop:packageDeb     # Linux
uv run tools/test_mcp.py
```

Wspólny kod w Kotlinie obejmuje model dokumentu, geometrię, edytor Compose, zapis i wymianę bibliotek. Android dostarcza zdarzenia MotionEvent i PdfRenderer. Desktop używa Compose Desktop, Skia i PDFBox. Publiczne kompilacje debug mają osobny identyfikator aplikacji. Do codziennych testów używaj podpisanego APK z Releases.
