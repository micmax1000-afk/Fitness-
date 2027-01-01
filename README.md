# Benessere e cibo

App Android per il cibo, la cucina e la salute: i dati restano sul telefono. Le parti con l'AI (chat del coach e chat di cucina) sono facoltative e usano la tua chiave.

- **Diario** del cibo (a mano, con codice a barre da Open Food Facts, con foto del pasto stimata dall'AI — Gemini, Groq, NVIDIA o OpenRouter, con porzione ½ / 1× / 1½ / 2× prima di salvare — o rimettendo un cibo mangiato di recente), calorie e macro del giorno
- **Prodotti sani**: cerca un prodotto per nome o codice a barre e guarda il punteggio salute 0-100 (formula trasparente: Nutri-Score 60, lavorazione NOVA 20, additivi 20; dati Open Food Facts, «dati insufficienti» se manca qualcosa), con positivi, negativi, alternative più sane e filtro «solo sani»
- **Acqua** con obiettivo, bicchiere a scelta e promemoria per bere (5 al giorno)
- **Fabbisogno** di calorie (Mifflin-St Jeor), BMI, obiettivo dell'acqua
- **Ricette**: scritte a mano, create con l'AI (più opzioni, preferenze, allergeni, anteprima e aggiunta al menu o alla spesa), adattate con l'AI, o salvate da Giallo Zafferano e da altri siti; **menu della settimana generato con l'AI** (la ricetta si legge dalla pagina, formato schema.org), con **modalità cucina** (passo per passo, schermo acceso, lettura a voce)
- **Menu della settimana** e **lista della spesa** (dalle ricette e dal menu; si condivide con altre app o con Web Launcher)
- **Peso e misure** (peso con BMI, pressione, glicemia, battito, temperatura, saturazione, vita, fianchi) con grafico; il peso alimenta il fabbisogno di calorie
- **Farmaci** con orari, promemoria, scorte che scendono quando segni la dose
- **Visite** con promemoria la sera prima e due ore prima
- **Scheda d'emergenza**, a scelta visibile anche a schermo bloccato
- **Referto per il medico** in PDF
- **Passi e sonno** da Health Connect (l'app dell'orologio li condivide col telefono): obiettivo dei passi, sonno con fasi, promemoria per andare a letto, sonno inserito a mano
- **Allenamento**: schede (serie, ripetizioni contate in automatico a ritmo regolabile o toccando, riposo con cronometro, bip e voce), Tabata e intervalli, allenamenti inseriti a mano, obiettivo settimanale con serie di settimane
- **Crea una scheda**: scegli stretching, mobilità, tutto il corpo, gambe, parte alta, addominali, cardio o schiena; durata e livello. L'app compone la scheda dal suo catalogo (riscaldamento, esercizi, allungamenti finali), sul telefono e senza internet; «Un'altra» la rifà diversa
- **Esercizi**: catalogo con ricerca, filtri (livello/attrezzo) e preferiti; creazione e adattamento con l'AI (più facile, senza attrezzi, ecc.); schede generate dal catalogo
- **Coach**: programma di più settimane (obiettivo, giorni, minuti) che cresce ogni settimana e si adatta con «Facile / Giusta / Difficile», al sonno e alle richieste del giorno (poco tempo, mal di schiena, niente salti, stanco)
- **Scrivi al coach**: chat con l'AI usando la propria chiave di Groq, Google Gemini, NVIDIA o OpenRouter (se uno non risponde si passa all'altro; il modello si sceglie dall'elenco del servizio); la chiave resta sul telefono, cifrata con Android Keystore ed esclusa da backup ed esportazione; al servizio vanno solo allenamenti, passi e sonno (età e peso solo se lo si sceglie). Le schede proposte si fanno subito o si salvano
- **Su misura**: test di forma guidato (flessioni, squat, plank, battito), età, peso, passi e battito a riposo adattano livello e esercizi; attrezzi che hai (manubri, kettlebell, elastico, corda, sbarra, sedia), spazio in casa, modalità silenziosa e parti del corpo da proteggere; programma di 4 settimane fatto con l'AI
- **Scheda completa di ogni esercizio**: passi, errori da evitare, respirazione, consiglio detto a voce, muscoli lavorati sulla sagoma, varianti più facile e più difficile (si cambiano anche durante la scheda), foto libere di free-exercise-db (pubblico dominio) e ricerca del video su MuscleWiki
- **Contro il tempo**: allenamenti a giri da finire il prima possibile, con record personale
- **Esercizi con il disegno**: 131 esercizi (con manubri, kettlebell, elastico, corda, sbarra, sedia o fitball, più equilibrio, stretching e respirazione guidata) con l'omino animato che mostra il movimento e la spiegazione; il disegno compare anche durante la scheda
- **Tre aree con la barra in basso**, con lo stesso linguaggio visivo (blu primario ovunque, verde solo per i successi, schede con sottotitolo e freccia, icone disegnate anche nei dialoghi): **Cibo** (riepilogo con anelli calorie e acqua, diario, ricette, menu, spesa, AI per la cucina), **Fitness** (home essenziale 1.12.0: riepilogo con anelli passi, allenamenti e sonno veri, pulsante grande INIZIA ALLENAMENTO e solo quattro accessi — Le mie schede, Esercizi, Tabata, Progressi; coach, Coach AI, passi e sonno restano raggiungibili dagli anelli, dalla scelta di Inizia, da Progressi e da «Tutto l'allenamento») e **Salute** (farmaci di oggi, peso e misure, visite, emergenza, referto). «Indietro» dalla Fitness o dalla Salute riporta su Cibo
- **Allenamento semplice** (1.12.0): nella scheda esercizio corrente con illustrazione, serie e ripetizioni, riposo con timer ad anello, pulsanti AVANTI e INDIETRO, Pausa/Riprendi in ogni modalità (automatico, a mano, a tempo, riposo, respiro e Tabata), Interrompi visibile con salvataggio facoltativo dell'allenamento parziale nello storico e riepilogo finale con durata, esercizi, serie e calorie stimate
- **Grafica unica** (1.12.0): un solo sistema in tutte le schermate — palette semantica chiaro/scuro, scala testi 12/14/16/20/28, pulsanti 50/56/64dp, spaziature e raggi unici, icone disegnate, barra in basso, conferme con Annulla, dialoghi Material con la stessa forma e indicatore di caricamento unico; leggibile anche su schermi piccoli e con carattere grande
- **Chat AI per la cucina** (1.13.0): la riga viola «AI per la cucina» in home Cibo apre una chat (non più le impostazioni): domande su ricette, menu e sostituzioni di ingredienti, e foto del piatto da galleria o fotocamera con anteprima rimovibile. Testo e foto partono solo toccando Invia, verso il servizio scelto (nome e modello scritti in schermata; foto compressa prima dell'invio). Dalla foto l'AI stima piatto, ingredienti probabili, porzione e calorie dichiarando l'incertezza: i valori si correggono (porzione ½ / 1× / 1½ / 2× o a mano) e finiscono nel diario solo dopo la conferma «Aggiungi al diario», mai da soli. Se il modello scelto non legge le foto, la foto non parte: l'app propone il modello con visione dello stesso servizio o le impostazioni AI. Senza chiave la chat invita ad attivarla (niente risposte finte); errori con Riprova senza perdere messaggio e foto. La conversazione resta solo sul telefono (testo e miniature piccole, fuori da backup ed esportazione) e si cancella con «Cancella conversazione»
- **Sonno che si aggiorna** (1.12.1): le ore inserite a mano contano subito in home, Progressi e coach e per quel giorno valgono più dell'orologio; una notte vecchia dell'orologio non fa più dire «sei stanco» per sempre e senza dato di stanotte la scheda non viene alleggerita
- **Meno passaggi** (1.10.0): «Inizia allenamento» in home parte davvero con la scheda o la sfida del coach di oggi (se è riposo o il coach non è impostato, scelta rapida in un tocco tra schede, generatore, coach, Tabata e contro il tempo); «Tutto l'allenamento» (anello Allenamenti o scelta di Inizia) raccoglie coach, Coach AI, contro il tempo, generatore, respirazione, allenamento a mano, storico e obiettivo settimanale
- **Menu ⋯ visibili e Annulla**: modifica/elimina su schede, esercizi (preferiti), ricette, menu della settimana, spesa, diario, farmaci e visite senza dover tenere premuto (la pressione lunga resta); le eliminazioni si possono annullare per qualche secondo con la barra «Annulla»
- **Bozze automatiche**: scheda, ricetta, farmaco, visita, pasto, scheda d'emergenza, misura, allenamento a mano, messaggio al coach e altre richieste AI si salvano da sole mentre scrivi e si ritrovano alla riapertura se chiudi senza salvare (le chiavi AI non vanno in bozza: nelle loro impostazioni l'uscita con modifiche non salvate chiede conferma)
- **Messaggi chiari ed errori con Riprova**: dopo ogni salvataggio l'app dice cosa è successo («Pasto aggiunto: … · 640 kcal», «Farmaco salvato: … · promemoria alle 08:00»); gli errori AI/rete si leggono per intero in un dialogo con «Riprova», senza perdere quello che avevi scritto
- **Progressi** (1.11.0, da home Fitness e Salute): una schermata sola con settimana e serie, peso con variazione e grafico, passi e sonno con medie e obiettivo, allenamenti degli ultimi 30 giorni, record «Contro il tempo», livello del coach e test di forma, calorie e acqua medie — solo dati già nell'app e nell'orologio, nessuna raccolta nuova; ogni sezione porta alla schermata dove quel dato si registra, e dove manca un dato c'è l'invito a cominciare
- **Impostazioni riordinate** (1.11.0): Aspetto, Obiettivi (passi, allenamenti a settimana, sonno — 8 ore di partenza, modificabile — acqua e fabbisogno di calorie, tutti in un posto e sempre modificabili anche nelle loro schermate), Promemoria, Intelligenza artificiale, I miei dati, Aggiornamenti e Info
- **Chiavi AI cifrate** (1.11.0): le chiavi dei servizi AI sono cifrate a riposo con Android Keystore (AES/GCM) e restano escluse da backup Android, esportazione e bozze; quelle salvate in chiaro dalle versioni precedenti si migrano da sole al primo uso, e se la cifratura non è disponibile la chiave resta utilizzabile come prima, senza perdersi
- **Tema scuro e carattere grande** (1.11.0): contrasti corretti per testi piccoli, pillole obiettivo e pulsanti in chiaro e scuro; schede e riepiloghi reggono il carattere a 1,3× senza tagliarsi
- **Promemoria attivi**: in Impostazioni la lista vera di tutti i promemoria (farmaci, visite, acqua, sonno, misure) in ordine di scadenza, con apertura della sezione e rimozione con Annulla
- **Intelligenza artificiale in un posto solo** (⚙️ → Intelligenza artificiale): chiavi di Groq, Gemini, NVIDIA e OpenRouter con «Prova la chiave» e «Ottieni la chiave», modello scelto dall'elenco, servizio da provare prima, lunghezza delle risposte del coach e cosa viene mandato. Ricette e menu hanno istruzioni proprie (non quelle del coach di allenamento) e ricevono solo gli allergeni da evitare; il coach riceve solo allenamenti, passi e sonno. Senza chiave l'app funziona uguale: «AI per la cucina» apre la chat con l'invito ad attivarla, gli altri pulsanti AI aprono queste impostazioni; con la chiave, «Coach AI» in «Tutto l'allenamento» apre la chat del coach
- **Tema** chiaro, scuro o come il telefono; icone disegnate dall'app, uguali su tutti i telefoni
- **Esporta / Importa**: un file con tutto. «Importa» legge anche i dati di Web Launcher (stessi nomi dei campi)
- **Aggiornamenti dall'app**: controllo manuale in Impostazioni e avviso automatico ogni 12 ore delle nuove versioni pubblicate su GitHub (le versioni «prova» sono escluse)

## Costruzione

```
gradle testDebugUnitTest assembleDebug
```

Su GitHub la costruzione parte a ogni modifica; sul ramo `main` crea la release con l'APK.
Per aggiornamenti installabili sopra la versione precedente servono i secret
`CIBO_KEYSTORE_BASE64` e `CIBO_KEYSTORE_PASSWORD` (alias `weblauncher`).

## Limiti

- Niente GPS né fascia cardio nell'allenamento. I passi vengono da Health Connect (serve un orologio o un'app che li conta).
- I prodotti di Open Food Facts li inseriscono gli utenti: controlla sempre l'etichetta.
