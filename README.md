# Bolt Profit Assistant — Android

Aplicație Android nativă Kotlin/Jetpack Compose pentru analiza locală a ofertelor Bolt Driver.

Codul sursă complet se află în arhiva `source/BoltProfitAssistant-src.zip`. Workflow-ul GitHub Actions dezarhivează proiectul, rulează testele unitare și construiește APK-ul debug.

Funcții implementate în cod:
- monitorizare prin Accessibility Service și captură MediaProjection cu acordul Android;
- OCR local cu ML Kit, limitat la situația în care Bolt Driver este în prim-plan;
- calculator configurabil pentru combustibil, comision și costuri/km;
- overlay cu rezultatul analizei;
- istoric Room și sumar zilnic;
- introducere manuală pentru ofertele care nu pot fi citite automat;
- fără curse demonstrative sau date prepopulate.

**Validare necesară înainte de utilizare operațională:** parserul presupune că prima distanță identificată este distanța de pickup, iar a doua este distanța cursei. Acest lucru trebuie confirmat pe o ofertă reală din versiunea Bolt Driver instalată pe telefon. Parserul refuză ofertele incomplete, în loc să inventeze distanțe.

Capturile sunt procesate local și nu sunt salvate pe disc. Textul OCR brut nu este păstrat în istoricul curselor. Aplicația nu se autentifică în Bolt, nu trimite comenzi și nu acceptă automat curse.

Build: JDK 17, Android SDK 35, Gradle 8.9, Android Gradle Plugin 8.7.3.