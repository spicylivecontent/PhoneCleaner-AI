# PhoneCleaner AI

Android-app som skannar telefonen den körs på, låter Claude (med webbsökning) bedöma vad som är säkert att ta bort, och rensar bara det du själv kryssar i och bekräftar. Allt går att ångra.

*Android app that scans the phone it runs on, asks Claude (with web search) what is safe to remove, and removes only what you tick and confirm. Everything can be undone. The app is in Swedish and English and follows the phone's language.*

## Så fungerar den

1. **Skanna** – läser paket, behörigheter, overlay, enhetsadmin, tillgänglighetstjänster, ikoner, batteri/data/lagring och inställningar. Ändrar ingenting.
2. **AI-research** – skickar olåsta paket till Claude API i omgångar om 15. Svaren cachas i en Room-databas så inget paket kostar två gånger.
3. **Granska listan** – grupperad lista med kryssrutor, sök och detaljer med källor. Kritiska paket är låsta.
4. **Rensa / Optimera** – backup-fil först, sedan bekräftelse med exakta kommandon, sedan körning. Logg över allt.
5. **Återställ** – ångra en ändring i taget eller allt.

Allt görs på samma telefon. Ingen dator, ingen andra telefon och ingen hjälpapp behövs.

## Claude styr telefonen

Appen har en tillgänglighetstjänst som låter Claude läsa skärmen och trycka, bläddra och skriva. Den arbetar bara medan ett uppdrag du startat pågår, och en stoppknapp syns hela tiden. Fasta regler i koden (`control/Guard.kt`) gäller oavsett vad Claude försöker:

- Bank-, id-, lösenords-, foto- och filappar, aviseringsfältet och appar du själv märkt som privata läses eller öppnas aldrig.
- Fabriksåterställning, upplåsning av bootloader, köp och inmatning av lösenord och koder är spärrade.
- Knappar som köper trycks aldrig. Kommer en fråga som bara går att bekräfta (till exempel "Fortsätt" med ett pris) frågar appen först och visar priset.
- Att radera, skicka, vidarebefordra, kommentera, gilla, följa, blockera, ringa, installera, ändra konton, ge behörigheter, återställa inställningar och starta om kräver ditt ja varje gång. Det gör också allt som skyddar telefonen: Play Protect, Hitta min enhet, VPN, privat DNS, okända appar och appar som får styra telefonen.
- Claude får trycka på "Logga in" efter ditt ja. Du legitimerar dig själv, och Claude väntar och ser inget av det.
- Autopiloten visar en lista över det den vill ta bort och ändra. Du kan bocka ur, säga ja eller avbryta.
- Varje steg loggas, även när Claude bara tittar, bläddrar eller väntar. Med anslutning jämförs systeminställningarna före och efter, så att ändringar kan ångras. Ändringar inne i appar kan inte ångras automatiskt.

Reglerna känner igen svenska och engelska texter.

## Filer

Appen hittar dubbletter, stora filer, gamla skärmbilder och nedladdningar, och kan sortera lösa filer i mappar. Allt sker lokalt, om användaren inte uttryckligen ber Claude titta på valda filer. Inget tas bort utan att användaren har valt det och svarat ja, det hamnar först i appens papperskorg och den töms aldrig automatiskt. Inget skrivs över, och sista kopian av en dubblett blir alltid kvar (`files/FileKit.kt`).

## Skydd mot promptinjektion

Text på skärmen, i filer, i appnamn och på webbsidor kan vara skriven för att lura en AI. Skyddet bygger därför inte på att Claude låter bli att lyda, utan på vad som är möjligt:

- Filhjälpen (`files/FileAdvisor.kt`) har inga verktyg. Den kan bara svara med val ur fasta listor, och appen kastar allt annat.
- Skärmstyrningen går genom `control/Guard.kt` oavsett vad Claude vill. Om text på skärmen försöker ge order (`control/Injection.kt`) måste användaren godkänna varje ändring resten av uppdraget.
- Claude kan be användaren göra något hemligt på telefonen men aldrig ta emot lösenord eller koder, och DNS-servrar begränsas till kända och användarens egen.
- En app som telefonen själv bedömer som misstänkt kan inte bli skyddad av att AI:n luras svara "behåll".

## Anslutning

För att ta bort appar behövs shell-rättigheter (ingen root). Appen använder telefonens egen Trådlösa felsökning. Claude kan slå på den, och appen läser parkopplingskoden från skärmen och ansluter själv. Några minuter efter att appen har lämnats stänger den av felsökningen igen, om den har fått rättigheten att slå på den nästa gång. Annars säger appen till att du kan stänga av den själv. [Shizuku](https://shizuku.rikka.app/) kan användas i stället om det redan är igång. API-nyckeln skrivs in i appen, krypteras med Android Keystore och finns aldrig i repot.

## Bygge och nedladdning

Varje push till `main` bygger en signerad APK med GitHub Actions och publicerar den som en **GitHub Release**. Öppna repots sida i mobilens webbläsare → **Releases** → ladda ner `PhoneCleanerAI.apk`.

Bygget kräver en *repository secret* med namnet `SIGNING_KEY`: Settings → Secrets and variables → Actions → **New repository secret**. Värdet är base64 av `<lösenord>:<base64 av nyckelfilen>`, allt på en rad.

Samma nyckel måste användas varje gång, annars går appen inte att uppdatera utan att avinstalleras först. Nyckeln ska aldrig checkas in.

## Bygga lokalt

```
export KEYSTORE_FILE=/sökväg/release.p12 KEYSTORE_PASSWORD=... KEY_ALIAS=phonecleaner KEY_PASSWORD=...
./gradlew assembleRelease
```

Utan dessa variabler byggs en osignerad release-APK.

## Tester

```
./gradlew testDebugUnitTest
```

Testerna kör appens riktiga logik mot en simulerad telefon (skalkommandon), en låtsasserver för Claude API och ritar upp alla skärmar på svenska och engelska. De kontrollerar bland annat att skanningen aldrig ändrar något, att låsta paket aldrig kan tas bort, att inget körs före bekräftelse och att allt går att återställa.
