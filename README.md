# Bolt Profit Assistant – Android

Aplicație Android Kotlin pentru analiza locală a ofertelor afișate în Bolt Driver.

## Funcționalități implementate în cod
- Accessibility Service filtrat pe pachetul Bolt Driver `ee.mtakso.driver`.
- Citirea textului expus de arborele de accesibilitate.
- Captură de ecran prin API-ul AccessibilityService pe Android 11+ și recunoaștere locală ML Kit când textul accesibilității nu poate fi parsat.
- Calculul estimării nete pe baza consumului, prețului carburantului, comisionului, altor costuri și pragurilor configurate.
- Overlay cu rezultatul analizei.
- Persistarea analizelor în Room și afișarea istoricului local.
- Setări persistente pe dispozitiv.

## Configurare
1. Instalează APK-ul.
2. Introdu consumul real al mașinii, prețul carburantului, comisionul aplicabil și costurile suplimentare.
3. Apasă „Salvează setările”.
4. Activează serviciul Bolt Profit Assistant în Setări Android → Accesibilitate.
5. Acordă permisiunea „Afișare peste alte aplicații”.
6. Deschide Bolt Driver și așteaptă afișarea unei oferte.

## Limitări care necesită validare pe dispozitiv
- Parserul trebuie calibrat pe capturi reale ale ofertelor Bolt Driver din România. Formatul poate varia în funcție de versiune, tipul ofertei și setările aplicației.
- Dacă sunt detectate două distanțe, codul presupune că prima este preluarea și a doua este cursa. Dacă este afișată una singură, o tratează ca distanță a cursei. Acest lucru trebuie confirmat pe capturi reale.
- Calculul este o estimare bazată pe costurile introduse de utilizator, nu o garanție a profitului real.
- Aplicația nu acceptă, nu refuză și nu controlează cursele Bolt.
- Captura Accessibility este disponibilă pe Android 11+ și poate eșua pentru ferestre securizate sau din restricții ale sistemului.
- Build-ul debug nu este un release Play Store și poate afișa avertismente Play Protect.