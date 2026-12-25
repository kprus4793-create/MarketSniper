# Market Sniper (Android 8.0+)

Czyta zaznaczony fragment ekranu (ML Kit OCR) i powiadamia o ofertach w Twoim limicie.
Nie klika, nie kupuje i nie ingeruje w Roblox. Regulaminy nie opisują wprost narzędzi OCR,
więc nie ma gwarancji, że są dozwolone. Sprawdź też zasady gry.

## Struktura
    app/src/main/AndroidManifest.xml
    app/src/main/java/pl/marketsniper/
      MainActivity.kt        konfiguracja, historia, zgody
      SniperService.kt       usługa pierwszoplanowa, pętla OCR
      OverlayController.kt   pływająca ikona i panel
      RegionSelectorView.kt  zaznaczanie marketu
      ScreenCapture.kt       MediaProjection
      OfferParser.kt         nazwy i ceny
      OfferTracker.kt        wykrywanie nowych ofert
      Notifier.kt            powiadomienia
      Store.kt               zapis lokalny
    app/src/main/res/        układy, kolory, teksty, ikony
    app/src/test/            testy parsera i trackera

## Budowanie APK
### A. Android Studio
1. Rozpakuj ZIP i wybierz File > Open > folder MarketSniper. Poczekaj na synchronizację.
2. Build > Build App Bundle(s) / APK(s) > Build APK(s).
3. Plik: app/build/outputs/apk/debug/app-debug.apk

### B. GitHub (bez Android Studio)
1. Wgraj zawartość folderu do nowego repozytorium, razem z ukrytym folderem .github.
2. Zakładka Actions > Build APK > Run workflow.
3. Pobierz artefakt MarketSniper-apk.

## Instalacja
1. Przenieś app-debug.apk na telefon i otwórz go.
2. Zezwól na instalowanie z tego źródła.
3. Jeśli Android blokuje nakładkę jako "ustawienie z ograniczeniami":
   Ustawienia > Aplikacje > Market Sniper > menu z trzema kropkami > Zezwól na ustawienia z ograniczeniami.

## Użycie
1. Wpisz walutę, budżet, limit okazji i układ marketu. Dodaj przedmioty z cenami.
   Dotknij przedmiotu na liście, aby go edytować.
2. "Uruchom nakładkę": włącz zgodę na nakładkę i przechwytywanie całego ekranu.
3. W Roblox otwórz market i sam ustaw sortowanie "Od najnowszych".
4. Ikona 🎯 > "Zaznacz market" (tylko lista ofert), potem START.
5. Po zakupie w grze naciśnij w aplikacji "Kupione". Budżet się zmniejszy.

Android pyta o zgodę na przechwytywanie przy każdym uruchomieniu nakładki.
Zablokowanie ekranu może zakończyć sesję.

## Ramka wokół okazji
Po START zielona ramka wskazuje ofertę w limicie. Nie blokuje dotyku: stuknij w ofertę w grze.
Po przewinięciu listy ramka może chwilę zostać w starym miejscu, więc sprawdź cenę przed zakupem.

## Enchanty
Wpisz je przy przedmiocie dokładnie tak, jak pokazuje gra. Przecinek: wymagane wszystkie.
Ukośnik: wystarczy jeden (Luck/Fortune). Działa tylko, gdy enchanty widać na liście ofert.

## Automatyczne saldo
W nakładce "Zaznacz saldo" i obejmij samą liczbę. Po 3 zgodnych odczytach waluta się aktualizuje,
a wydana kwota schodzi z budżetu (nie trzeba klikać "Kupione"; nie klikaj, bo odejmie dwa razy).
Działa tylko z pełną liczbą (nie 1.2M). Wydatki poza marketem też się liczą.

## Test OCR
Gdy aplikacja nie widzi ofert: otwórz market, w nakładce naciśnij "Test OCR",
potem w aplikacji "Kopiuj wynik testu OCR" i wklej wynik do czatu.

## Ograniczenia
- Parser nie był testowany na Twojej grze. OCR może mylić ozdobne czcionki i ikony walut.
- Nazwa i cena powinny być w osobnych liniach albo w jednym wierszu listy.
- W układzie listy brana jest liczba najbardziej po prawej.
- W układzie listy przedmiot "X 2" może zostać odczytany jako "X" za 2, jeśli obserwujesz "X".
- Aplikacja widzi tylko to, co jest na ekranie. Nie odświeża i nie przewija marketu.
- Panel zasłaniający market ukrywa oferty przed OCR, dlatego go minimalizuj.

## Testy
    ./gradlew testDebugUnitTest
