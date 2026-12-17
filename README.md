# Ride Profit Assistant – Android

Aplicație Android Kotlin pentru analizarea locală a ofertelor afișate în Bolt Driver și Uber Driver.

## Platforme și identificarea ofertelor
- Bolt Driver Android package: `ee.mtakso.driver`
- Uber Driver Android package: `com.ubercab.driver`
- AccessibilityService monitorizează doar aceste aplicații.
- Citește textul expus de arborele de accesibilitate; folosește OCR local ML Kit pe Android 11+ dacă textul nu poate fi parsat.
- Parserul Uber cere tarif explicit în RON/lei, distanța de preluare și distanța cursei. Ofertele incomplete sunt respinse și nu primesc un verdict de profit.

## Calcul și istoric
- Costurile vehiculului sunt configurate local.
- Comisioanele Bolt și Uber sunt setări separate.
- Pentru Uber, comisionul trebuie introdus explicit și salvat; până atunci analiza apare ca incompletă, fără să prezinte un profit net fictiv.
- Istoricul păstrează platforma fiecărei oferte (BOLT/UBER).
- Room migration 1→2 adaugă platforma și păstrează istoricul existent.

## Configurare
1. Instalează APK-ul.
2. Configurează consumul, carburantul, costurile/km și comisioanele reale pentru fiecare platformă.
3. Salvează setările.
4. Activează Ride Profit Assistant în Setări Android → Accesibilitate.
5. Acordă permisiunea „Afișare peste alte aplicații”.
6. Deschide Bolt Driver sau Uber Driver și așteaptă o ofertă.

## Limite importante
- OCR-ul și formatul cardurilor trebuie validate pe versiunea instalată local a Uber Driver. Screenshot-ul furnizat este folosit pentru testarea parserului, nu ca sursă de date de producție.
- Interfața Uber poate varia după oraș, tipul cursei, versiunea aplicației și experimentele de produs. Orice layout necunoscut este ignorat până la calibrare; nu sunt inventate distanțe.
- Valoarea afișată în oferta Uber este tratată ca suma brută de intrare în calculator. Comisionul Uber se scade numai conform procentului real introdus de utilizator. Confirmă în raportul tău Uber dacă acel tarif este înainte sau după taxa Uber pentru a evita dubla scădere.
- Istoricul de curse și plățile contului Uber nu sunt sincronizate prin API în această versiune. Monitorizarea ofertelor înseamnă doar citirea locală a cardului de ofertă afișat.
- Aplicația nu acceptă, nu refuză și nu apasă butoane în aplicațiile platformelor.
- Rezultatele sunt estimări bazate pe costurile configurate, nu profit contabil sau garanție de venit.
