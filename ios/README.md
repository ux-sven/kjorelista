# Kjørelista – iOS

Native iOS-app (Swift 6 + SwiftUI, iOS 18.0+) for kjørebok-tjenesten Kjørelista. Felles oppførsel for iOS og
Android er beskrevet i [`../docs/spesifikasjon.md`](../docs/spesifikasjon.md). Appen bruker samme Supabase-backend
som webløsningen (tabellene `trips` og `profiles`, Edge-funksjonen `delete-account` i `../supabase/functions`).

- Bundle-ID: `com.svenway.kjorelista`, navn på hjemskjerm: «Kjørelista»
- Avhengigheter (Swift Package Manager): [supabase-swift](https://github.com/supabase/supabase-swift) 2.x og
  [purchases-ios](https://github.com/RevenueCat/purchases-ios) 5.x (produktet `RevenueCat`, ikke RevenueCatUI)
- Ingen tredjeparts UI-biblioteker

## Bygge

Krever Xcode 16 eller nyere (prosjektet bruker filsystem-synkroniserte grupper, så nye `.swift`-filer
i `Kjorelista/` blir automatisk med i bygget – ingen manuell redigering av prosjektfilen).

```sh
# Simulator
xcodebuild -scheme Kjorelista -destination 'platform=iOS Simulator,name=iPhone 17 Pro' build

# Release for enhet (uten signering, for å sjekke at alt kompilerer)
xcodebuild -scheme Kjorelista -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

Eller åpne `Kjorelista.xcodeproj` i Xcode. Swift-pakkene hentes automatisk første gang.

**App Store:** sett `DEVELOPMENT_TEAM` (Signing & Capabilities i Xcode), øk `CURRENT_PROJECT_VERSION`/
`MARKETING_VERSION`, og velg *Product → Archive*. App-ikonet er et enkelt 1024×1024-bilde uten alfakanal.

## Kjøre i demomodus

Demomodus bruker faste eksempeldata (Kari Nordmann, 5 turer relativt til
dagens dato). Alt ligger i minnet, og **appen gjør ingen nettverkskall** – Supabase-klienten opprettes ikke
engang. Innlogging, registrering og «glemt passord» er simulert, og «Slett konto» gir bare en feilmelding.

Aktiveres med launch-argumentet `-demo` eller miljøvariabelen `KJORELISTA_DEMO=1`:

```sh
scripts/run-demo.sh                     # bygger, installerer og starter i første bootede simulator
scripts/run-demo.sh <simulator-UDID>    # eller i en bestemt simulator

# manuelt
xcrun simctl install booted build/Build/Products/Debug-iphonesimulator/Kjorelista.app
xcrun simctl launch booted com.svenway.kjorelista -demo
```

I Xcode: skjemaet har argumentet `-demo` forhåndsutfylt under *Edit Scheme → Run → Arguments* (skru det på).

> Bruk alltid demomodus til testing. Produksjonsdatabasen har aktive brukere – ikke logg inn med ekte
> kontoer, ikke opprett testkontoer og ikke kall slett konto.

## Kjørelista Pluss (kjøp i appen)

Eksport (PDF og CSV) krever Kjørelista Pluss; alt annet er gratis. Kjøp går gjennom RevenueCat
(se «Kjørelista Pluss» i [`../docs/spesifikasjon.md`](../docs/spesifikasjon.md) for produkter og regler).

- **API-nøkkel:** den offentlige iOS-nøkkelen fra RevenueCat (`appl_…`) settes i `Config.revenueCatAPIKey`
  i `Kjorelista/Core/Config.swift`. Er den tom, virker appen som før, men paywallen viser
  «Kjøp er ikke tilgjengelig ennå» (og eksport er låst).
- **Oppsett i RevenueCat:** entitlement `pluss`, offering `default` med pakkene `$rc_monthly`, `$rc_annual`
  og `$rc_lifetime` (produktene `kjorelista_pluss_monthly`, `kjorelista_pluss_annual`, `kjorelista_pluss_lifetime`).
- **Identitet:** `PlussStore` kaller `Purchases.logIn(<Supabase-bruker-id>)` ved innlogging og `logOut()` ved
  utlogging, slik at Pluss følger kontoen på tvers av plattformer.
- **Kode:** `Data/PlussStore.swift` (status, priser, kjøp, gjenoppretting), `Features/Pluss/PaywallView.swift`
  (egen paywall), seksjonen «Kjørelista Pluss» i Innstillinger, og sperren i `HomeView` (eksporten som ble
  forsøkt kjøres automatisk etter vellykket kjøp).
- **Demomodus:** RevenueCat konfigureres ikke. Paywallen viser eksempelpriser (29 kr/mnd, 199 kr/år, 399 kr
  livstid), «kjøp» slår på Pluss i minnet, og «Administrer abonnement» lar deg slå det av igjen.
- **Testing av ekte kjøp** gjøres med sandkasse-/TestFlight-konto, aldri med ekte betaling.

## Prosjektstruktur

```
Kjorelista.xcodeproj/          Prosjekt + delt skjema «Kjorelista»
Kjorelista/
  App/KjorelistaApp.swift      @main, miljø (språk, tema, locale), RootView (innlogget / ikke innlogget)
  Core/
    Config.swift               Supabase-URL og anon-nøkkel, RevenueCat-nøkkel, kontakt-e-post, demo-flagg, versjon
    Models.swift               Trip, NewTrip, UserProfile, AppUser
    Format.swift               Port av format.ts (datoer som lokal dato, tall, varighet) + MonthStats
    Theme.swift                Farger fra theme.tsx (lys/mørk), ThemePreference
    Haptics.swift              Port av haptic.ts
  Data/
    Backend.swift              Protokoll for auth + turer
    SupabaseBackend.swift      supabase-swift: auth (Keychain, auto-refresh), trips, profiles, delete-account
    DemoBackend.swift          Demodata i minnet
    SessionStore.swift         Port av session.tsx (@Observable)
    PlussStore.swift           Kjørelista Pluss via RevenueCat (demo: i minnet)
  Localization/
    Localizable.xcstrings      String Catalog (nb + en) – GENERERT
    L10n.generated.swift       Typede oppslag t.trips.addNew / s.settings – GENERERT
    Localization.swift         Språkvalg som overstyrer systemspråket, AppSettings (språk + tema)
  Features/
    Login/LoginView.swift      login.tsx
    Home/HomeView.swift        index.tsx: stor tittel, verktøylinje, FAB, liste, eksport, slett
    Home/MonthSwiper.swift     Sveip mellom måneder (UIPanGestureRecognizer som bare tar vannrette sveip)
    Home/MonthlySummaryView.swift  MonthlySummary.tsx
    Home/TripRowView.swift     TripRow.tsx
    Trip/TripFormView.swift    trip.tsx: ny / rediger / dupliser, forslag til strekning, validering
    Settings/SettingsView.swift, PrivacyView.swift
    Pluss/PaywallView.swift    Paywall for Kjørelista Pluss
    Export/Report.swift        report.ts: HTML-mal → PDF (WKWebView + UIPrintPageRenderer, A4), CSV med BOM
    Export/ReportStyle.swift   CSS kopiert uendret fra report.ts
  Assets.xcassets              AppIcon (1024, single-size), Logo (samme bilde), AccentColor
scripts/
  generate-strings.mjs         Genererer String Catalog + Swift-oppslag fra translations.ts/appStrings.ts
  run-demo.sh                  Bygg + installer + start i demomodus
```

### Tekster og språk

Tekstene ligger i `Kjorelista/Localization/Localizable.xcstrings` (norsk og engelsk), som er fasit på iOS.
Legg til eller endre tekster der, og generer deretter de typede oppslagene (`t.trips.addNew`, `s.settings`):

```sh
node scripts/generate-strings.mjs   # skriver Kjorelista/Localization/L10n.generated.swift
```

Tilsvarende tekster for Android ligger i `../android/app/src/main/res/values*/strings.xml` og må holdes i takt.

Språkvalget i Innstillinger overstyrer systemspråket: oppslag gjøres i `nb.lproj`/`en.lproj` direkte, og
`\.locale` settes til `nb_NO`/`en_GB` slik at datovelgere og tallformat følger valget. Standard er norsk hvis
enheten er satt til nb/no/nn, ellers engelsk. Språk og tema lagres i UserDefaults med samme nøkler som
Expo-appen (`drive-log-language`, `driving-log-theme`).

Eksportert rapport (PDF/CSV) er alltid på norsk, som i webløsningen.

## TestFlight og App Store

Prosjektet er satt opp med automatisk signering mot team `XE253SCCM3`. Xcode må være logget inn med
Apple-kontoen (Xcode → Innstillinger → Kontoer), og appen må finnes i App Store Connect med bundle-ID
`com.svenway.kjorelista`.

```sh
scripts/testflight.sh            # bygg Release og last opp til App Store Connect (TestFlight)
scripts/testflight.sh --export   # bare lag build/export/Kjorelista.ipa
```

Build-nummeret settes automatisk til tidspunktet, så hver opplasting får et nytt nummer. Versjonsnummeret
(`MARKETING_VERSION`, nå 2.0) endres i prosjektet. `Kjorelista/PrivacyInfo.xcprivacy` er personvernmanifestet
App Store krever (UserDefaults, e-post, navn og kjøreturer knyttet til kontoen, ingen sporing).


## Xcode Cloud

Arbeidsflyten (workflow) settes opp i Xcode (**Product → Xcode Cloud → Create Workflow**) og lagres hos Apple,
ikke i repoet. Det som ligger i repoet:

- Delt skjema `Kjorelista` og `Package.resolved` (Xcode Cloud henter supabase-swift og purchases-ios selv).
- `ci_scripts/ci_post_xcodebuild.sh`: skriver de fem siste commit-meldingene til «Hva skal testes» i TestFlight.

Anbefalt arbeidsflyt: start ved endringer på `main` i `ios/`, handling **Archive (iOS)**, distribusjon
**TestFlight (intern testing)**, Xcode-versjon «Latest Release». Xcode Cloud nummererer builds selv (1, 2, 3 …);
det er gyldig fordi versjon + build-nummer bare må være unikt. Lokale opplastinger med `scripts/testflight.sh`
bruker formatet ÅÅÅÅ.MDD.TMM og kolliderer ikke.
