# EIM · Laboratorul 10 — VoIP și SIP

Aplicația Android din modulul `labtasks-kotlin` folosește Linphone SDK 5.3.96 pentru înregistrare SIP și apeluri audio. Am testat un apel către `thetestcall@sip.linphone.org` pe un emulator Android cu API 35. Înregistrarea prin **TCP** a reușit, iar Wireshark a surprins trafic **RTP în ambele sensuri**.

[Cerințele laboratorului](https://eim.pages.upb.ro/lab10/exercises.html#activitate-de-laborator)

## Rulare

1. Deschide directorul `Laborator10` în Android Studio și rulează modulul `labtasks-kotlin`.
2. Introdu numele de utilizator fără `@domain` și parola contului Linphone. Folosește domeniul `sip.linphone.org` și selectează **TCP**.
3. Apasă **Register** și acordă acces la microfon. La înregistrarea cu succes apare ecranul de apel.
4. Introdu `thetestcall@sip.linphone.org` în câmpul **SIP address** și apasă **Call**.
5. Încheie apelul cu **Hang Up**, apoi apasă **Unregister**.

În testul inițial, înregistrarea SIP prin UDP a eșuat cu `io error` după aproximativ 32 de secunde. Cu TCP, aplicația a trecut în starea `RegistrationState.Ok`. Alegerea TCP se aplică semnalizării SIP. Vocea a circulat prin UDP.

## Exercițiul 9 — Analiza capturii Wireshark

Pentru a include întreaga sesiune, captura se pornește pe calculatorul Linux înainte de **Register** și se oprește cu `Ctrl+C` după **Unregister**.

```bash
sudo tcpdump -i any -s 0 -w /tmp/lab10.pcap 'tcp port 5060 or udp'
```

Filtrul de afișare folosit în Wireshark a fost `sip || rtp || rtcp || sdp`. Numerele de pachet de mai jos se referă la captura acestui apel. Fișierul PCAP rămâne local deoarece poate conține voce și date de autentificare SIP.

### 1. Ce port și ce server folosește REGISTER?

În pachetul **69**, calculatorul trimite cererea `REGISTER sip:sip.linphone.org` de la `192.168.50.7:54836` către **`176.31.149.179:5060`**, prin TCP.

| Pachet | Mesaj SIP | Semnificație |
|---|---|---|
| 69 | `REGISTER` | Clientul solicită înregistrarea. |
| 70 | `401 Unauthorized` | Serverul solicită autentificarea. |
| 73 | `REGISTER` | Clientul reia cererea cu datele de autentificare. |
| 76 | `200 Registration successful` | Serverul confirmă înregistrarea. |

### 2. Ce adrese se observă înainte și după NAT?

Am comparat adresa anunțată în antetul SIP `Via`, adresa sursă din captura de pe Linux și valorile returnate de server în `Via` din pachetul **219**, răspunsul `200 OK` la `INVITE`.

| Punct de observație | Adresă și port SIP | Unde apar |
|---|---|---|
| Emulator Android | `10.0.2.16:58818` | Adresa declarată de client în `Via` |
| Calculator Linux | `192.168.50.7:54836` | Antetele IPv4 și TCP ale cererii |
| Adresa publică văzută de server | `109.100.xxx.xxx:54836` | Parametrii `received` și `rport` din răspuns |

Portul sursă se schimbă între emulator și calculator, de la `58818` la `54836`. Serverul vede tot portul `54836`. Ultimii doi octeți ai IP-ului public sunt mascați în acest document.

### 3. De ce apar două cereri INVITE? Sunt retransmisii?

**Nu se observă retransmisii SIP ale cererii INVITE în secvența analizată.** A doua cerere răspunde solicitării de autentificare din partea proxy-ului.

| Pachete | Schimb de mesaje |
|---|---|
| 211, 212, 214 | Clientul trimite `INVITE`, primește `407 Proxy Authentication Required` și confirmă răspunsul prin `ACK`. |
| 215, 217 | Clientul trimite un nou `INVITE` cu autentificare, iar proxy-ul răspunde cu `100 Trying`. |
| 219, 225 | Destinația acceptă apelul prin `200 OK`, iar clientul confirmă prin `ACK`. |

### 4. Ce codificare folosește semnalul audio?

Wireshark identifică **G.711 μ-law (PCMU)** în ambele sensuri, de exemplu în pachetele **227** și **238**. Tipul de sarcină utilă RTP este `0`. La 8.000 de eșantioane pe secundă și 8 biți pe eșantion, debitul audio este de **64 kbit/s pe sens**, fără antete.

### 5. Ce dimensiune și ce rată au pachetele de voce?

Vocea circulă prin **RTP peste UDP/IPv4**. Între pachetele 227 și 228, timestamp-ul RTP crește cu 160 de unități. Acest interval corespunde valorii `a=ptime:20` din răspunsul SDP.

| Parametru | Calcul | Rezultat |
|---|---|---|
| Durată audio per pachet | 160 eșantioane / (8.000 eșantioane/s) | 20 ms |
| Rată nominală pe sens | 1 / (0,020 s) | 50 pachete/s |
| Date audio | 160 eșantioane × 1 octet | 160 B |
| Pachet IPv4 | 20 B IPv4 + 8 B UDP + 12 B RTP + 160 B audio | 200 B |
| Dimensiune afișată în Wireshark | 20 B Linux cooked capture v2 + 200 B IPv4 | 220 B |

Cei 20 B suplimentari provin din formatul capturii Linux. Rata de 50 de pachete/s este cea nominală, calculată din durata audio a unui pachet.

### 6. Ce adrese folosește traficul de voce și cum au fost negociate?

Clientul trimite oferta SDP în `INVITE` (pachetul **215**), iar serverul trimite răspunsul SDP în `200 OK` (pachetul **219**). Câmpul `c=` indică adresa de recepție, iar `m=audio` indică portul RTP, profilul și tipurile de date acceptate.

| Parametru SDP | Oferta clientului (215) | Răspunsul serverului (219) |
|---|---|---|
| Adresă de recepție | `10.0.2.16` | `176.31.149.179` |
| Port RTP anunțat | `59067` | `17234` |
| Profil | `RTP/AVP` | `RTP/AVP` |
| Codecuri audio | Opus, Speex, PCMU, PCMA | PCMU, PCMA |

În captura de pe Linux, pachetele RTP circulă între **`192.168.50.7` și `176.31.149.179`**. NAT explică diferența dintre adresa privată anunțată de emulator în SDP și cea observată pe calculator. Portul `59067` aparține ofertei emulatorului. Pentru a afla portul efectiv după NAT, se verifică antetul UDP al unui pachet RTP, de exemplu pachetul 227.