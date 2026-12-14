# Panel Energii

Aplikacja na Androida z kafelkami. Pobiera dane z trzech chmur:

- **SolarEdge**: moc chwilowa z wykresem dnia, produkcja dziś, w miesiącu, w roku i od początku. Przy liczniku SolarEdge dochodzi przepływ mocy (dom/sieć).
- **Tuya**: wszystkie wartości (DP) z Twoich urządzeń, np. moc, energia, temperatura czy stan przełącznika. Kliknięcie kafelka przełącznika włącza lub wyłącza urządzenie.
- **Energa – Mój Licznik**: stany licznika A+/A−, pobór i oddanie dziś oraz wczoraj, z wykresem godzinowym.

Kafelki możesz dowolnie układać. Wciśnij ✏️, przytrzymaj kafelek i przeciągnij go w nowe miejsce. Przycisk `1/2` zmienia szerokość kafelka, a ✕ go usuwa. Przyciskiem „Dodaj kafelek” dodasz dowolną wartość.

przygotował Okty

---

## 1. Zbudowanie APK (bez Android Studio)

1. Na GitHubie utwórz nowe repozytorium, np. `PanelEnergii`, jako **prywatne**. W repo jest klucz podpisu aplikacji.
2. Wgraj do niego całą zawartość tego folderu. Pliki zaczynające się od kropki (`.github`, `.gitignore`) też muszą trafić do repo. Najprościej zrobić to przez git:
   ```
   git init && git add . && git commit -m "Panel Energii"
   git branch -M main
   git remote add origin https://github.com/okty111-ux/PanelEnergii.git
   git push -u origin main
   ```
3. Zakładka **Actions** pokaże wtedy uruchomiony proces „Zbuduj APK”. Trwa on ok. 4–6 minut.
4. Gotowy plik znajdziesz w zakładce **Releases** jako `PanelEnergii-N.apk`. Pobierz go na telefonie i zainstaluj, zgadzając się na instalację z nieznanych źródeł.
5. Każdy kolejny `push` buduje nową wersję. Instaluje się ona jako aktualizacja, a ustawienia zostają.

## 1a. Instalacja na telewizorze (Google TV / Android TV, np. TCL)

Ta sama aplikacja działa na telefonie i na telewizorze. Na TV obsługujesz ją strzałkami pilota.

1. Na telewizorze zainstaluj ze Sklepu Play aplikację **Downloader** (AFTVnews).
2. Na telewizorze otwórz Ustawienia → Aplikacje → Dostęp specjalny → **Instalowanie nieznanych aplikacji** i zezwól aplikacji Downloader.
3. W aplikacji Downloader wpisz adres:
   `https://github.com/okty111-ux/PanelEnergii/releases/latest/download/PanelEnergii.apk`
   (działa, gdy repozytorium jest **publiczne**; w repo nie ma żadnych haseł, bo klucze wpisujesz w aplikacji)
4. Zainstaluj. Ikona „Panel Energii” pojawi się na liście aplikacji.

**Ustawienia bez wpisywania pilotem:** na TV wybierz Ustawienia → **Odbierz ustawienia z telefonu**. Telewizor pokaże adres i PIN. Na telefonie w Ustawieniach → Telewizor wpisz adres i PIN i naciśnij **Wyślij na telewizor**. Oba urządzenia muszą być w tej samej sieci Wi-Fi.

**Na TV:** strzałkami wybierasz kafelek. **OK na przełączniku Tuya** włącza go lub wyłącza. W trybie edycji (✏️) przyciski ◀ ▶ przesuwają kafelek, a `1/2` zmienia jego szerokość.

## 2. Dane dostępowe

### SolarEdge
Wejdź do portalu monitoringu SolarEdge i otwórz **Administracja → Dostęp do instalacji → Dostęp do API**. Zaakceptuj warunki i wygeneruj **klucz API**. **Site ID** to numer w adresie strony Twojej instalacji.
> SolarEdge ma limit 300 zapytań na dobę. Aplikacja wysyła 3 zapytania i odświeża dane najwyżej co 15 minut, więc mieści się w limicie.

### Tuya
1. Wejdź na https://iot.tuya.com i otwórz **Cloud → Development → Create Cloud Project**. Jako Data Center wybierz to, w którym masz konto Smart Life lub Tuya (w Polsce zwykle **Central Europe**).
2. W zakładce **Devices → Link App Account → Add App Account** zeskanuj kod QR w aplikacji Smart Life lub Tuya (Ja → ikona skanera).
3. W zakładce **Service API** musi być aktywne **IoT Core**. Okres próbny trzeba co jakiś czas przedłużać (Extend Trial Period). Jeśli dane z Tuya przestaną przychodzić, zacznij od sprawdzenia tego.
4. Z zakładki **Overview** skopiuj **Access ID** i **Access Secret** do aplikacji.

### Energa – Mój Licznik
Podajesz ten sam e-mail i hasło, co na mojlicznik.energa-operator.pl. Aplikacja korzysta z nieoficjalnego API aplikacji mobilnej Energi, tego samego co integracja Home Assistant „Energa My Meter API”. Dane godzinowe spływają z opóźnieniem, dlatego „dziś” bywa puste albo niepełne, a pełne dane widać w kafelkach „wczoraj”.

## Bezpieczeństwo
Hasła i klucze są zapisane tylko w pamięci prywatnej aplikacji na telefonie. Kopia zapasowa jest wyłączona. Aplikacja łączy się bezpośrednio z serwerami SolarEdge, Tuya i Energi, bez żadnego pośrednika.

## Struktura kodu
- `sources/SolarEdgeSource.kt`, `TuyaSource.kt`, `EnergaSource.kt`: klienci API
- `DashboardViewModel.kt`: odświeżanie, limity i układ kafelków
- `ui/DashboardScreen.kt`: kafelki z przeciąganiem
- `ui/SettingsScreen.kt`: ustawienia
