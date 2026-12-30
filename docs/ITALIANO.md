# VelaCast Lite per Android TV

![Anteprima della schermata iniziale](anteprima.png)

L’immagine è un’anteprima disegnata su PC. Il televisore usa il proprio carattere di sistema.

## Prima prova

1. Installa l’APK firmato su Android TV 8 o successivo, con processore ARM. Disattiva il debug dopo l’installazione.
2. Collega il televisore e l’iPhone alla stessa rete privata. Il televisore può essere collegato anche via Ethernet.
3. Apri VelaCast Lite sulla TV e attendi **In ascolto**. Sul telefono apri **Centro di Controllo → Duplica schermo** e seleziona il nome mostrato sulla TV.
4. Inserisci il PIN solo sul dispositivo Apple. Hai 60 secondi. Se la richiesta è inattesa, annullala con **OK**.
5. Prova un tuo video con audio, ruota il telefono, attendi dieci secondi e torna in verticale. Ripeti il passaggio più volte.
6. Per interrompere premi **OK** o **Indietro** sulla TV. Premi **OK** per avviare un nuovo ascolto.

Dopo dieci minuti di attesa l’ascolto si sospende. Se il ricevitore non compare,
controlla la rete ospiti, l’isolamento tra dispositivi, il multicast e la VPN.
Per vedere un video online usa la duplicazione dell’intero schermo. Il telefono
scarica il video. Alcuni servizi mostrano uno schermo nero per i contenuti protetti.

## Riservatezza

La ricezione avviene sulla rete privata locale. L’app non offre account, pubblicità,
registrazione o caricamento di filmati. Il telefono può visualizzare notifiche
personali sullo schermo duplicato. Attiva una modalità di concentrazione per nasconderle.
Chiunque sia sulla rete locale può vedere l’annuncio del ricevitore.

Per impedire l’accesso a Internet a tutta la TV imposta un blocco sul router anche
per IPv6, mantenendo la comunicazione locale. Lascia connesso a Internet il telefono.
Vedi [come funzionano i controlli](../SECURITY.md).

## Stato della versione

La versione 1.0.0-rc6 rafforza il filtro RTSP prima dell’associazione,
la verifica della chiave in `pair-verify` e la resistenza del server ai
tentativi di connessione da altri dispositivi sulla rete locale. La
compilazione e i test su PC non attestano automaticamente la compatibilità
su ogni modello di TV o decoder hardware.
