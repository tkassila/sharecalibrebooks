Olet arkkitehti tässä 2 projektissa: 1 projekti on javafx ohjelma, joka käynnistyessään toimii http palvelimena toisella tämän hakemiston flutter client projektille. 

Käytä hyväksi parhaat tavat ja design patternit. Tee koodista modulaarista ja helposti ylläpidettävää. Käytä selkeitä ja ytimekkäitä nimiä. Tee koodista selkeää ja helppoa lukea.

1. Arkkitehtuuri ja periaatteet

Köytä molemmissa käyttliittymissä kielinä suomi (otelus) sekä englnati. Älä koskaan kirjoita Calibren metadata.db-tietokantaan äläkä muokkaa/siirrä Calibren kirjatiedostoja. Eikä kirjatiedostoja ei kirjoitetaa, vain jaetaan sellaisenaan kuin ovat.

1.1 Projekteista

1.2 Flutter android client

Se on flutter android client kohdalle 1.3. Flutter client on olemassa, mutta se vaatii uudistamista. Kirjoita dart kielellä ja tarpeen tullen kotlin kielellä esim taustapalvelu, jos tarvitaan. Jos kyseessä on taustapalvelu, se pitää pystyä käynnistämään/sammuttamaan myös gui:n kautta. Eli varmaan kirjojen haku serveriltä ja synkronointi. Koodin komentointi englanniksi.  Käytä parhaita flutter tapoja ja design patterneja. Tee koodista modulaarista ja helposti ylläpidettävää. Käytä selkeitä ja ytimekkäitä nimiä. Tee koodista selkeää ja helppoa lukea.

 Kyseessä ei ole calibre reader ohjelma, vaan erillinen ohjelma, joka vain hakee serveriltä ja tallettaa androidin määäräämään hakemistoon kyseessä olevia kirjoja sen mukaan mitä palvelin jakaa. Kirjat tallennetaan automaattisesti oletuksena /Books hakemistoon. 

Client tallettaa ainoastaan sen mukaan mitä palvelin päättää jakaa: yleensä jakaa sellaisia kirjoja, joita ei ole jaettu kyseiselle clientille (client id=laitteen id jne, ei mielellään ip osoite). Tai serveri voi päättää päivittää kaikki kirjat esim serveri käyttäjän vaatimuksesta serveriltä. (Eli kirjan/kirjojen varisinaisena lukuohjelmana toimii toinen ohjelma.) Tämä client vain kirjoittaa käyttäjän määräämään android hakmeistoon, joka on oletuksena /Books . Myös sererin ip osoite wifi-verkossa sekä portti on käyttäjän määärämää. Kirjoja on tallennettuna useassa formaatissa pdf, epub ja .mobi formaateissa. Kaikki kirjat tallennetaan samaan hakemistoon. 

1.3 JavaFx server +gui

Kirjoita koodi java ohjelmointikielellä ja Koodin komentointi englanniksi. Käytä parhaita java tapoja ja design patterneja. Tee koodista modulaarista ja helposti ylläpidettävää. Käytä selkeitä ja ytimekkäitä nimiä. Tee koodista selkeää ja helppoa lukea.

Kun gui ja ohjelma on käynnissä, se toimii http palvelimena ja tarjoaa rajapinnan flutter clientille. Päätarkoituksena on jakaa calibre kirjaston kirjastoja "server" ohjelman avulla, niiin, että client tallettaa uudet tai muuttuneet kirjat sekä niiden metadatan omalle koneelleen luettavaksi ja muokattavaksi. Esimerkiksi romaanisarjan 2 osaa on luettu ja niihin on tehty merkintöjä ja korjauksia, joita halutaan jakaa muille lukijoille tai itselle myöhemmin tai myös muille ihmisille. Samoin on luettavaa kirjastoa, jota halutaan synkronoida toiseen laitteeseen. Eli kirjaa pidetään siitä millon kirjaaa on muutettu, lisätty, milloin se on jaettu millekin laitteelle ja mikä kirja on jaettu. Clientin tekemiäs mahdollisia muutoksia ei tule kirjata "serverille" eikä calibre metadata.db:hen. Se on vain lukua varten ja ohjelman jakotietoja tallennetaan erikseen. Calibre metadata sql tietokataan tunnistetaan yleensä kirjan calibre id:llä, mutta jos se on muuttunut ja ei osu yhteen esim title eli kirjan nimikkeen ja formaatin kanssa, käytetään mmm title hakua jne. Ratkaisevaa päivittämiselle tms on koska kirja on viety kyseiselle laitteelle, tai se on aivan uusi kirja tai on päivitetty myöhemmin.

2. Projektirakenne, teknologiapino ja komennot (kohta 1.1)

Hakemistot:
sharercalibrebooks/ – Java 21, JavaFX 21.0.6, Maven (./mvnw), modulaarinen projekti (module-info.java – huomioitava aina uusia riippuvuuksia lisättäessä). Käytetään Javalin kirjstoa http palvelimena. Käytä Javalinin virtual threads'eja.
receivecalibrebooks/ – Flutter (Dart SDK ^3.14.0, Android-kohdealusta).
Build-, ajo- ja testikomennot (ja sääntö, että agentti ajaa nämä muutosten jälkeen):
JavaFX: ./mvnw test ja ./mvnw clean javafx:run
Flutter: flutter analyze ja flutter test

2.1 Käyttöliittymä: 1 gui näkymä

3. Tiedostojen ja hakemistojen selaus

4. Testauskäytäntö

- Headless-testattavuus: Javalin HTTP-palvelin ja synkronointilogiikka pidetään erillään JavaFX-käyttöliittymästä, jotta palvelin voidaan käynnistää testeissä ilman GUI:ta vapaaseen porttiin (`app.start(0)`).
- Automaattitestit:
  - Serveri (`./mvnw test`): käytetään väliaikaista testi-Calibre-kirjastoa, jossa `metadata.db` on tiedosto-oikeuksiltaan read-only (varmistaa ettei kantaan koskaan kirjoiteta), sekä pieniä testi-`.epub`/`.pdf`/`.mobi`-tiedostoja. Testataan koko ketju `sync -> download -> ack`, seuraava tyhjä `sync`, muutoksen / pakotetun päivityksen havaitseminen, fallback-tunnistus (`title` + `format`) ja tiedostonimien sanitointi (ääkköset, erikoismerkit).
  - Client (`flutter analyze` ja `flutter test`): testataan synkronointilogiikkaa, `.tmp` -> SHA-256 -> lopullinen tiedosto -tallennusta sekä virhetilanteita (katkeava yhteys, väärä tarkistussumma) mock- tai paikallista Dart-testipalvelinta vastaan.
- E2E- ja laitetestaus (serveri <-> Android-client):
  - Android-emulaattori yhdistää host-koneen palvelimeen osoitteella `10.0.2.2:<portti>`.
  - Fyysinen Android-laite USB:lla: `adb reverse tcp:<portti> tcp:<portti>`, jolloin client yhdistää suoraan `127.0.0.1:<portti>`-osoitteeseen (Wi-Fi-testissä käytetään koneen lähiverkon IP-osoitetta).
  - Ladatut tiedostot voidaan tarkistaa laitteelta/emulaattorilta komennolla `adb shell ls -la /sdcard/Books`.

5. Tehdyt muutokset ja korjauslinjaukset (Changelog / Decision log)

- 2026-12-09 – [API] Kaksivaiheinen synkronointiprotokolla (`POST /api/v1/pin/{pin}/clients/{clientId}/sync` JSON-manifesti -> `GET /api/v1/pin/{pin}/books/{bookUid}/download` binääri-stream -> per-book `POST .../ack` -> `POST .../sync/complete`). Kertakäyttöinen 6-numeroinen vaihtuva PIN-koodi (palvelimen generoima) välitetään aina osana HTTP-polkua, ei kyselyparametrissa eikä pysyvässä perus-URL:ssa.
- 2026-12-09 – [Server] Toteutettu `sharercalibrebooks` (Java 21, JavaFX 21, Javalin 6.7.0 virtual threads, JPMS `module-info.java`, read-only Calibre `metadata.db` -luku, oma SQLite `share_state.db` vakaalla `book_uid`-tunnistuksella + `title`/`format`/`sha256` fallbackilla, 1-näkymäinen FI/EN GUI, headless-integraatiotestit).
- 2026-12-09 – [Client] Uudistettu `receivecalibrebooks` (Flutter/Dart + Kotlin Android-tallennussilta): ei taustapalvelua (synkronointi GUI:n käynnistyessä ja synkronointinapista), tuki sekä suoralle `/Books`-hakemistolle että Android SAF -kansionvalitsimelle, `.tmp` -> SHA-256 -> atomisesti kohdekansioon, kirjametadata tallennetaan sovelluksen omaan hakemistoon, FI/EN käyttöliittymä.
- 2026-12-09 – [Server/UI] Lisätty skannausdialogi (`Luetaan kirjojen tietoja...` + OK, sulkeutuu myös automaattisesti skannauksen päättyessä), päivitetty tyhjä laiteteksti (`Ei vielä yhdistettyjä laitteita`) ja nappi (`Jaa valittu kirja tälle laitteelle`), rajattu oikean reunan laitelista kuluvan istunnon aikana PIN:illä yhdistäneisiin laitteisiin (1 aktiivinen kohdelaite kerrallaan) sekä lisätty laite- ja kirjakohtainen uudelleenjakojono (`client_book_resend`) niin, että aktiivista laitetta vaihdettaessa kirjojen valinta säilyy muuttumattomana.
- 2026-12-09 – [Server/UI] Lisätty kirjarivien ja tilasarakkeen visuaalinen osoitus (`BookSyncState`: Uusi / Muuttunut / Jonossa / Ajan tasalla / Pois jaosta + yleinen tila ilman laitetta), yleinen ja laitekohtainen `Jakotila`-suodatin (`ShareStatusFilter`), kirjastosuodattimen `Kaikki kirjastot` -valinta sekä yläpalkin yhteenvetolaskuri (`Uusia / Muuttuneita / Jonossa`).
- 2026-12-09 – [Docs/UI/Assets] Lisätty kaksikielinen (FI/EN) sisäänrakennettu käyttöohje molempiin sovelluksiin (JavaFX `Ohje`/`Help` -dialogi + Flutter `HelpScreen`), kirjoitettu `README.md`-dokumentaatio juureen sekä molemmille aliprojekteille (`sharercalibrebooks/README.md`, `receivecalibrebooks/README.md`) ja lisätty Flutter-sovellukselle Android-ikoni (kaikki mipmap-tiheydet + API 26+ adaptive icon + `assets/icon/app_icon.png`).
- 2026-12-09 – [Server/Client] Korjattu Javalin GZIP-pakkauksen ja `Content-Length`:in ristiriita (`config.http.disableCompression()` + clientin `Accept-Encoding: identity`), korjattu samannimisten kirjojen `book_uid`-törmäys (`CatalogService`/`ShareStateRepository`), lisätty clientin `Keskeytä`-painike ja jatkumislaskurit sekä toteutettu formaattiprioriteetti `PDF > EPUB > MOBI` samalle nimikkeelle (`PreferredFormatSelector`).
- 2026-12-10 – [Server/Client/Metadata] Laajennettu palvelimen read-only Calibre SQL -luku täysiin metatietoihin (`description`, `publisher`, `languages`, `pubDate`, `identifiers`, `rating`, `hasCover`, `calibreUuid`) ja `metadataSha256`-vertailuun (`METADATA_UPDATED` päivittää pelkän metadatan lataamatta kirjaa uudelleen). Client kirjoittaa keskitetyn `/Books/calibre_metadata.json` -tiedoston (indeksoitu `booksByFileName[fileName]`) toista ohjelmaa varten; lisätty malli `calibre_metadata.example.json`.
- 2026-12-11 – [Server/Client/UI] Lisätty `/Books`-/SAF-hakemiston todellisen tiedostoinventaarion tarkistus (poistetut kirjat ladataan uudelleen), manuaalinen `Uusi PIN` -nappi katkaisee aktiiviset yhteydet ja tyhjentää istunnon laitelistan, Android-client lähettää automaattisesti laitemallin (`deviceModel`, esim. `Samsung SM-S918B (Android 14)`), JavaFX-päänäkymään lisätty reaaliaikainen siirtopalkki (`ProgressBar` + `✓`/`✖`-laskurit + `⬇ Siirretään...` -rivitila), lokin scrollauskontrolli + `Avaa loki` -dialogi (kopioi valittu/kaikki) sekä erillinen `DeviceHistoryDialog` aikaisemmin yhdistäneiden laitteiden kirjatilanteen suodattamiseen, jonottamiseen, pakotukseen ja vanhojen offline-laitteiden poistoon.
- 2026-12-11 – [Server/DB/Concurrency] Korjattu suodatettujen kirjalistojen ja `DeviceHistoryDialog`-ikkunan rinnakkaiset päivityskilpatilanteet (`AtomicLong refreshGeneration` + `updatingDeviceList` + kaikkien suodattimien uudelleenrakennus) sekä toteutettu optimistinen lukitus (`version` + `updated_at`) `share_state.db`-tauluihin (`clients`, `book_identity`, `client_deliveries`, `libraries`), jotta vanhentuneet päivitykset eivät ylikirjoita uudempaa dataa.
- 2026-12-11 – [Server/UI/Locking] Lisätty tiukka yhden laitteen siirtoesto (`409 Conflict` / `SYNC_IN_PROGRESS` + `syncClaimLock`), liukuva 3 min inaktiivisuusaikakatkaisu taustavalvojalla (`PinSessionManager` + `BookHttpServer` -> `SYNC_TIMED_OUT` + automaattinen PIN-kierto), SQLite `busy_timeout = 5000` sekä siirron aikainen JavaFX-muokkauslukko (`MainViewController` + `DeviceHistoryDialog`), jossa `Uusi PIN` ja `Pysäytä palvelin` pysyvät aina hätäkatkaisuna.
