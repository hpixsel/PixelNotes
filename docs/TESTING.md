# Pierwsza sesja w PixelNotes

Wydanie 0.2.0 służy do prób na kopiach materiałów. Samsung Notes może pozostać głównym archiwum.

## Tablet

1. Otwórz „Obszar dopuszczalny”, przejdź na stronę 2 i oprzyj dłoń na ekranie. Napisz ułamek i kilka małych indeksów. Sprawdź szybkie kreski, kropki i gumkę z przyciskiem S Pen. Palce przesuwają stronę i zmieniają powiększenie.
2. Stuknij ikonę wykresu dwukrotnie. Wybierz pierwszą ćwiartkę, zastosuj i przeciągnij rysikiem po stronie. Zaznacz ikonę przyciągania na górnym pasku. Narzędziem odcinka połącz (0, 6) z (6, 0), potem (0, 8) z (4, 0). Przecięcie powinno wypaść w (2, 4).
3. Włącz wypełnienie, wybierz wielokąt i wskaż (0, 0), (4, 0), (2, 4) i (0, 6). Zatwierdź znakiem ✓. Zaznacz całość ramką, powiel, przesuń i cofnij. Zmiana parametrów osi dotyczy tylko osi. Linie i tekst są niezależnymi obiektami.
4. Po komunikacie „Zapisano” zamknij aplikację, uruchom ją ponownie i sprawdź stronę. W ustawieniach biblioteki wyeksportuj kopię .pixelnotes do osobnego folderu.

5. Na dolnym pasku stuknij **+**, dodaj zakładkę „Ćwiczenia” i napisz coś na jej stronie. Przełączaj zakładki i sprawdź osobną numerację. Na ostatniej stronie przeciągnij kartkę w górę za dolną krawędź. Po wibracji puść, a potem cofnij dodanie strony.
6. Stuknij nazwę pisaka obok palety i porównaj cienkopis, ołówek i pędzel. Ikona palety otwiera dodatkowe pastele. Po narysowaniu osi XY zmień podziałkę przyciskami − i +.

## Synchronizacja

Na komputerze i tablecie wybierz ikonę dwóch strzałek w bibliotece. Wpisz na tablecie prywatny adres IPv4 komputera i jednorazowy kod. Na komputerze kliknij „Nasłuchuj”, a na tablecie „Połącz”. Oba urządzenia muszą być w tej samej sieci z dostępnym portem TCP 39481. Nasłuch kończy się po jednym połączeniu lub dwóch minutach. Nie udostępniaj portu w internecie.

Zmień tytuł tego samego zeszytu niezależnie na obu urządzeniach i ponów synchronizację. Sprawdź, czy obie wersje są dostępne, również w koszu. Przy przerwanym połączeniu powtórz wymianę. Wiadomości są szyfrowane, pliki na dysku i ręczne eksporty są jawne.

## Powtórka

Zaznacz kilka obiektów na stronie, otwórz ikonę gwiazdek i zapisz ZIP. Po rozpakowaniu sprawdź obraz i JSON. Wskaż agentowi katalog oraz instrukcję README.txt lub użyj [MCP](../README.md#ai). Zaimportuj wynik .md w panelu powtórek. Jeden zeszyt przechowuje jedną bieżącą powtórkę. Import kolejnej zastępuje poprzednią.

W zgłoszeniu błędu podaj wersję, system i najkrótszą sekwencję kroków. Użyj danych przykładowych, aby nie publikować prywatnych notatek.

<a id="samsung-notes"></a>
## Samsung Notes

Samsung Notes zapisuje notatki w plikach .sdocx z pojedynczymi kreskami, naciskiem i kolorem. W Samsung Notes zaznacz notatki, wybierz **Udostępnij → Plik Samsung Notes** i zapisz je w folderze Pobrane. Jednorazowy skrypt migracji na komputerze tworzy z nich paczkę .pixelnotes. Nie jest jeszcze częścią aplikacji. Pismo, zakreślacze, linie, figury, pola tekstowe i obrazy stają się edytowalnymi obiektami. Podręczniki PDF zachowują oryginalny plik, a notatki trafiają nad stronę jako osobna warstwa. Paczkę wczytasz przez **Ustawienia → Scal z plikiem .pixelnotes**.

Ciemny tusz z jasnego papieru jest rozjaśniany, podobnie jak w trybie ciemnym Samsung Notes. Gęsto próbkowane kreski są upraszczane z dokładnością około 0,2 mm. Oryginały .sdocx pozostają nietknięte.
