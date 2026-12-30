// Lampe de chevet : ESP32-C3 Super Mini + ruban de 3 LED RGB, pilotée en Bluetooth par l'appli Android.
#include <Adafruit_NeoPixel.h>
#include <ArduinoJson.h>
#include <HTTPClient.h>
#include <HTTPUpdate.h>
#include <NetworkClientSecure.h>
#include <NimBLEDevice.h>
#include <Preferences.h>
#include <WiFi.h>
#include <esp_ota_ops.h>
#include <sys/time.h>
#include <time.h>
#include "effets.h"
#include "logique.h"

constexpr int VERSION = 9;  // même numéro que versionCode de l'appli, contrôlé par publier.sh
#define DEPOT "https://github.com/axelou017/lampe-chevet/releases/latest/download/"

// ---- Câblage ----
#define RUBAN_3_FILS 1  // 1 : ruban 5V / DATA / GND. 0 : ruban + / R / G / B (avec 3 transistors)
#ifndef RUBAN_RGBW
#define RUBAN_RGBW 0     // 1 : ruban 3 contacts avec LED blanche en plus (SK6812 RGBW)
#endif
constexpr int NB_LED = 3;
constexpr int PIN_DATA = 4;                         // ruban 3 fils
constexpr int PIN_R = 4, PIN_G = 5, PIN_B = 6;      // ruban 4 fils
constexpr int PIN_BOUTON = 9;                       // bouton BOOT de la carte

// shortcut: heure française écrite en dur, à envoyer depuis l'appli si la lampe change de pays
#define FUSEAU "CET-1CEST,M3.5.0,M10.5.0/3"

#define UUID_SERVICE "7b1e0001-5a3c-4c8e-9d61-2f0c4a6b8e10"
#define UUID_COMMANDE "7b1e0002-5a3c-4c8e-9d61-2f0c4a6b8e10"
#define UUID_ETAT "7b1e0003-5a3c-4c8e-9d61-2f0c4a6b8e10"

constexpr int NB_REVEILS = 4;
constexpr int TAILLE_MSG = 512;
constexpr int TAILLE_NOM = 20;  // octets, le nom doit tenir dans l'annonce Bluetooth
constexpr int NB_BRANCHEMENTS = 5;  // de suite, moins de 10 s chacun : la lampe oublie son téléphone

struct Led { uint32_t rgb = 0xFFB46B; int lum = 100; };  // lum 0 à 100, 0 = LED éteinte

struct Reglages {
  bool on = true;
  uint32_t rgb = 0xFFB46B;
  int lum = 60;   // 0 à 100
  int mode = 0;   // 0 fixe, 1 respiration, 2 bougie, 3 arc-en-ciel, 4 océan
  Reveil reveils[NB_REVEILS] = {{false, 7, 0, 31, 30}, {false, 9, 0, 96, 30}, {false, 8, 0, 0, 20}, {false, 8, 0, 0, 20}};
  bool nuitOn = false;
  int nuitDe = 22 * 60, nuitA = 7 * 60;
  // Nouveaux champs toujours à la fin : charger() relit ainsi les réglages d'une version plus ancienne.
  bool sep = false;  // chaque LED a sa couleur et son intensité
  Led led[NB_LED];
  bool coucherOn = false;  // extinction tous les jours à coucherA
  int coucherA = 23 * 60;
} reg;

Preferences prefs;
QueueHandle_t file, fileSon;  // le son a sa case à lui : il ne prend jamais la place d'un réglage
NimBLECharacteristic *carEtat;
String nom;
#if RUBAN_3_FILS
Adafruit_NeoPixel ruban(NB_LED, PIN_DATA, (RUBAN_RGBW ? NEO_GRBW : NEO_GRB) + NEO_KHZ800);
#endif

uint32_t aSauver = 0;                 // millis du dernier changement, 0 = rien à écrire
time_t ignoreJusqua[NB_REVEILS] = {}; // réveil arrêté ou mis en pause jusqu'à cette heure
bool enCours[NB_REVEILS] = {};
int reveilActif = -1;
float progresReveil = 0;
uint32_t debutDemo = 0, debutNotif = 0;
uint32_t debutDodo = 0, dureeDodo = 0;
Couleur couleurNotif{};
bool notifAppel = false, notifRappel = false;
float son[NB_LED] = {}, forceSon = 0;   // niveaux du multimédia, 0 à 1
uint32_t dernierSon = 0;

// ---------- Outils ----------
bool heureConnue() { return time(nullptr) > 1700000000; }
void changer() { aSauver = millis() | 1; }

void envoyer(const Couleur *c) {
#if RUBAN_3_FILS
  // Chaque LED arrondit à un seuil différent : 3 fois plus de paliers quand la lumière est très faible.
  for (int i = 0; i < NB_LED; i++) {
    auto v = [i](float x) { return (uint8_t)min(255.f, powf(constrain(x, 0.f, 1.f), 2.2f) * 255 + (i + 0.5f) / NB_LED); };
    ruban.setPixelColor(i, v(c[i].r), v(c[i].g), v(c[i].b));
  }
  ruban.show();
#else
  auto v = [](float x) { return (uint32_t)(powf(constrain(x, 0.f, 1.f), 2.2f) * 4095); };
  ledcWrite(PIN_R, v(c[0].r)); ledcWrite(PIN_G, v(c[0].g)); ledcWrite(PIN_B, v(c[0].b));
#endif
}

// ---------- Mémoire ----------
void sauver() {
  prefs.putBytes("reg", &reg, sizeof reg);
  aSauver = 0;
}
void charger() {
  size_t n = prefs.getBytesLength("reg");
  Reglages lu;
  if (n && n <= sizeof lu && prefs.getBytes("reg", &lu, n) == n) reg = lu;
}

// ---------- Wi-Fi : sert uniquement à retrouver l'heure sans le téléphone ----------
void demarrerWifi() {
  String ssid = prefs.getString("ssid", "");
  if (ssid.isEmpty()) return;
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(ssid.c_str(), prefs.getString("pass", "").c_str());
  configTzTime(FUSEAU, "pool.ntp.org", "time.google.com");
}

// ---------- État envoyé à l'appli ----------
void publierEtat() {
  JsonDocument d;
  d["on"] = reg.on; d["rgb"] = reg.rgb; d["lum"] = reg.lum; d["mode"] = reg.mode; d["sep"] = reg.sep;
  for (int i = 0; i < NB_LED; i++) { d["led"][i][0] = reg.led[i].rgb; d["led"][i][1] = reg.led[i].lum; }
  JsonArray rs = d["rev"].to<JsonArray>();
  for (auto &r : reg.reveils) {
    JsonArray a = rs.add<JsonArray>();
    a.add((int)r.on); a.add(r.h); a.add(r.m); a.add(r.jours); a.add(r.duree);
  }
  d["nuit"][0] = (int)reg.nuitOn; d["nuit"][1] = reg.nuitDe; d["nuit"][2] = reg.nuitA;
  d["coucher"][0] = (int)reg.coucherOn; d["coucher"][1] = reg.coucherA;
  d["dodo"] = dureeDodo ? (dureeDodo - min(dureeDodo, millis() - debutDodo) + 59999) / 60000 : 0;
  d["actif"] = reveilActif;
  d["heure"] = heureConnue();
  d["wifi"] = WiFi.status() == WL_CONNECTED;
  d["v"] = VERSION;
  d["nom"] = nom;
  char buf[TAILLE_MSG];
  size_t n = serializeJson(d, buf, sizeof buf);
  carEtat->setValue((uint8_t *)buf, n);
  carEtat->notify();
}

// ---------- Réveil ----------
void finirReveil(int i) {
  if (reg.reveils[i].jours == 0) { reg.reveils[i].on = false; changer(); }
  enCours[i] = false;
}
void arreterReveil(bool pause) {
  debutDemo = 0;
  time_t maintenant = time(nullptr);
  for (int i = 0; i < NB_REVEILS; i++) {
    if (!enCours[i]) continue;
    if (pause) { ignoreJusqua[i] = maintenant + 10 * 60; continue; }
    ignoreJusqua[i] = maintenant + reg.reveils[i].duree * 60L + MAINTIEN;
    finirReveil(i);
  }
  reveilActif = -1;
}
void verifierReveils() {
  int avant = reveilActif;
  reveilActif = -1;
  if (heureConnue()) {
    time_t maintenant = time(nullptr);
    tm t; localtime_r(&maintenant, &t);
    long s = ((t.tm_wday + 6) % 7) * JOUR + t.tm_hour * 3600L + t.tm_min * 60L + t.tm_sec;
    for (int i = 0; i < NB_REVEILS; i++) {
      long e = avanceeReveil(reg.reveils[i], s);
      if (e < 0) { if (enCours[i]) finirReveil(i); continue; }
      bool ignore = maintenant < ignoreJusqua[i];
      if (ignore && !enCours[i]) continue;
      enCours[i] = true;  // reste vrai pendant une pause
      if (ignore) continue;
      reveilActif = i;
      progresReveil = min(1.f, e / (reg.reveils[i].duree * 60.f));
    }
  }
  if (avant != reveilActif) publierEtat();
}

// ---------- Extinction programmée ----------
void verifierCoucher() {
  static int avant = -1;
  if (!reg.coucherOn || !heureConnue()) return;
  time_t maintenant = time(nullptr);
  tm t; localtime_r(&maintenant, &t);
  int minute = t.tm_hour * 60 + t.tm_min;
  if (minute == avant) return;  // une seule fois : rallumer la lampe juste après reste possible
  avant = minute;
  Coucher quoi = coucher(minute, reg.coucherA);
  if (!reg.on || quoi == RIEN) return;
  if (quoi == ETEINDRE) { reg.on = false; dureeDodo = 0; changer(); }
  else if (!dureeDodo) { dureeDodo = (BAISSE * 60 - t.tm_sec) * 1000UL; debutDodo = millis(); }
  publierEtat();
}

// ---------- Annonce Bluetooth : le nom, et si la lampe attend un téléphone ----------
void annoncer() {
  const uint8_t libre[] = {0xFF, 0xFF, prefs.getString("tel", "").isEmpty()};  // 0xFFFF : aucun fabricant
  NimBLEDevice::setDeviceName(nom.c_str());
  NimBLEAdvertising *adv = NimBLEDevice::getAdvertising();
  adv->reset();
  adv->addServiceUUID(UUID_SERVICE);
  adv->setManufacturerData(libre, sizeof libre);
  adv->enableScanResponse(true);
  adv->setName(nom.c_str());
  if (!NimBLEDevice::getServer()->getConnectedCount()) adv->start();
}

// ---------- Commandes reçues ----------
void traiter(const char *msg) {
  JsonDocument d;
  if (deserializeJson(d, msg)) return;
  String c = d["c"] | "";
  if (c == "son") {  // 25 fois par seconde : ni sauvegarde ni réponse
    for (int i = 0; i < NB_LED; i++) son[i] = constrain(d["n"][i] | 0, 0, 100) / 100.f;
    forceSon = constrain(d["f"] | 0, 0, 100) / 100.f;
    dernierSon = millis() | 1;
    return;
  }
  if (c == "heure") {
    long long utc = d["utc"] | 0LL;
    if (utc > 1700000000) { timeval tv{(time_t)utc, 0}; settimeofday(&tv, nullptr); }
  } else if (c == "lampe") {
    reg.on = d["on"] | reg.on;
    reg.rgb = (d["rgb"] | reg.rgb) & 0xFFFFFF;
    reg.lum = constrain(d["lum"] | reg.lum, 1, 100);
    reg.mode = constrain(d["mode"] | reg.mode, 0, 4);
    reg.sep = d["sep"] | reg.sep;
    for (int i = 0; i < NB_LED; i++) {
      Led &l = reg.led[i];
      l.rgb = (d["led"][i][0] | l.rgb) & 0xFFFFFF;
      l.lum = constrain(d["led"][i][1] | l.lum, 0, 100);
    }
    if (!reg.on) dureeDodo = 0;
    changer();
  } else if (c == "notif") {
    time_t maintenant = time(nullptr);
    tm t; localtime_r(&maintenant, &t);
    bool silence = reg.nuitOn && heureConnue() && dansPlage(t.tm_hour * 60 + t.tm_min, reg.nuitDe, reg.nuitA);
    if (silence) return;
    couleurNotif = depuisRgb(d["rgb"] | 0xFFFFFF);
    notifAppel = d["appel"] | false;
    notifRappel = d["rappel"] | false;
    debutNotif = millis() | 1;
    return;
  } else if (c == "finnotif") {
    notifAppel = notifRappel = false;
    debutNotif = 0;
    return;
  } else if (c == "reveil") {
    int i = d["i"] | -1;
    if (i < 0 || i >= NB_REVEILS) return;
    Reveil &r = reg.reveils[i];
    r.on = d["on"] | false;
    r.h = constrain(d["h"] | 7, 0, 23);
    r.m = constrain(d["m"] | 0, 0, 59);
    r.jours = (d["jours"] | 0) & 0x7F;
    r.duree = constrain(d["duree"] | 30, 1, 60);
    enCours[i] = false;
    ignoreJusqua[i] = 0;
    // Réveil réglé juste après son heure : on attend la prochaine fois au lieu d'allumer tout de suite.
    if (heureConnue()) {
      time_t maintenant = time(nullptr);
      tm t; localtime_r(&maintenant, &t);
      long e = avanceeReveil(r, ((t.tm_wday + 6) % 7) * JOUR + t.tm_hour * 3600L + t.tm_min * 60L + t.tm_sec);
      long montee = r.duree * 60L;
      if (e >= montee) ignoreJusqua[i] = maintenant + montee + MAINTIEN - e;
    }
    changer();
  } else if (c == "dodo") {
    int min = constrain(d["min"] | 0, 0, 120);
    dureeDodo = min * 60000UL;
    debutDodo = millis();
    if (min) reg.on = true;
  } else if (c == "nuit") {
    reg.nuitOn = d["on"] | false;
    reg.nuitDe = constrain(d["de"] | 1320, 0, 1439);
    reg.nuitA = constrain(d["a"] | 420, 0, 1439);
    changer();
  } else if (c == "coucher") {
    reg.coucherOn = d["on"] | false;
    reg.coucherA = constrain(d["a"] | 1380, 0, 1439);
    changer();
  } else if (c == "stop") {
    arreterReveil(false);
  } else if (c == "pause") {
    arreterReveil(true);
  } else if (c == "demo") {
    debutDemo = millis() | 1;
  } else if (c == "nom") {
    String n = d["nom"] | "";
    n.trim();
    if (n.isEmpty() || n.length() > TAILLE_NOM) return;
    prefs.putString("nom", nom = n);
    annoncer();
  } else if (c == "wifi") {
    prefs.putString("ssid", d["ssid"] | "");
    prefs.putString("pass", d["pass"] | "");
    WiFi.disconnect(true);
    demarrerWifi();
  }
  publierEtat();
}

// ---------- Lumière ----------
Couleur aube(float p) {
  constexpr Couleur rouge{1, .16, 0}, orange{1, .55, .15}, blanc{1, .82, .6};
  Couleur c = p < .5f ? melange(rouge, orange, p * 2) : melange(orange, blanc, p * 2 - 1);
  return fois(c, .08f + .92f * p);
}

void dessiner() {
  uint32_t ms = millis() | 1;  // comme les heures de début, sinon l'une d'elles peut tomber 1 ms dans le futur
  float s = ms / 1000.f;
  Couleur px[NB_LED] = {};

  if (dureeDodo && ms - debutDodo >= dureeDodo) {
    dureeDodo = 0; reg.on = false; changer(); publierEtat();
  }
  if (debutDemo && ms - debutDemo > 25000) debutDemo = 0;

  if (debutDemo || reveilActif >= 0) {
    Couleur c = aube(debutDemo ? min(1.f, (ms - debutDemo) / 20000.f) : progresReveil);
    for (auto &p : px) p = c;
  } else if (reg.on) {
    float lum = reg.lum / 100.f;
    if (dureeDodo) lum *= 1 - (float)(ms - debutDodo) / dureeDodo;
    for (int i = 0; i < NB_LED; i++) {
      Couleur base = reg.sep ? depuisRgb(reg.led[i].rgb) : reg.mode == 2 ? BOUGIE : depuisRgb(reg.rgb);
      px[i] = fois(effet(reg.mode, ms, i, base), lum * (reg.sep ? reg.led[i].lum / 100.f : 1));
    }
  }

  // Allumage, extinction et changements passent en fondu au lieu de sauter.
  static Couleur fondu[NB_LED] = {};
  static uint32_t avant = 0;
  float pas = ms - avant, part = 1 - expf(-pas / 120);
  avant = ms;
  for (int i = 0; i < NB_LED; i++) px[i] = fondu[i] = melange(fondu[i], px[i], part);

  // Réaction au son : après le fondu, qui l'adoucirait trop. Sans nouvelle du téléphone, la lumière revient à la normale.
  static float gain[NB_LED] = {1, 1, 1};
  bool suit = dernierSon && ms - dernierSon < 600 && !debutDemo && reveilActif < 0;
  if (!suit && ms - dernierSon >= 600) dernierSon = 0;
  for (int i = 0; i < NB_LED; i++) {
    gain[i] = suivreSon(gain[i], suit ? reaction(son[i], forceSon) : 1, pas);
    px[i] = fois(px[i], gain[i]);
  }

  if (debutNotif && !notification(ms - debutNotif, notifAppel, notifRappel, couleurNotif, max(.45f, reg.on ? reg.lum / 100.f : 0.f), px, NB_LED))
    debutNotif = 0;
  envoyer(px);
}

// ---------- Bluetooth ----------
struct Serveur : NimBLEServerCallbacks {
  void onDisconnect(NimBLEServer *, NimBLEConnInfo &, int) override { NimBLEDevice::startAdvertising(); }
  // La lampe garde son premier téléphone et refuse tous les autres. Voir oublierTelephone().
  void onAuthenticationComplete(NimBLEConnInfo &info) override {
    if (!info.isEncrypted()) { NimBLEDevice::getServer()->disconnect(info.getConnHandle()); return; }
    if (!connu(info.getIdAddress())) {
      if (prefs.getString("tel", "").length()) {
        NimBLEDevice::deleteBond(info.getIdAddress());
        NimBLEDevice::getServer()->disconnect(info.getConnHandle());
        return;
      }
      prefs.putString("tel", info.getIdAddress().toString().c_str());
      annoncer();
    }
  }
  bool connu(const NimBLEAddress &a) { return prefs.getString("tel", "") == a.toString().c_str(); }
} serveur;

struct Commande : NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *car, NimBLEConnInfo &info) override {
    if (!serveur.connu(info.getIdAddress())) return;
    std::string v = car->getValue();
    if (v.size() >= TAILLE_MSG) return;
    char m[TAILLE_MSG] = {};
    memcpy(m, v.data(), v.size());
    if (strstr(m, "\"c\":\"son\"")) xQueueOverwrite(fileSon, m);
    else xQueueSend(file, m, 0);  // traité dans loop() : le Bluetooth tourne sur une autre tâche
  }
} commande;

// Téléphone perdu ou lampe donnée : la brancher et débrancher 5 fois de suite. Elle clignote en bleu, ses réglages restent.
void oublierTelephone() {
  if (esp_reset_reason() != ESP_RST_POWERON) return;
  int n = prefs.getUChar("branche", 0) + 1;
  if (n >= NB_BRANCHEMENTS) {
    n = 0;
    prefs.remove("tel");
    NimBLEDevice::deleteAllBonds();
    couleurNotif = {0, .3, 1};
    debutNotif = millis() | 1;
  }
  prefs.putUChar("branche", n);
}

void demarrerBluetooth() {
  nom = prefs.getString("nom", "Lampe chevet");
  NimBLEDevice::init(nom.c_str());
  NimBLEDevice::setMTU(517);
  NimBLEDevice::setSecurityAuth(true, false, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_NO_INPUT_OUTPUT);
  NimBLEServer *srv = NimBLEDevice::createServer();
  srv->setCallbacks(&serveur);
  NimBLEService *svc = srv->createService(UUID_SERVICE);
  svc->createCharacteristic(UUID_COMMANDE, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_ENC, TAILLE_MSG)->setCallbacks(&commande);
  carEtat = svc->createCharacteristic(UUID_ETAT, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::NOTIFY, TAILLE_MSG);
  srv->start();
  oublierTelephone();
  annoncer();
}

// ---------- Prise USB : mêmes commandes que le Bluetooth, une par ligne ----------
void lireUsb() {
  static char l[TAILLE_MSG];
  static size_t n = 0;
  while (Serial.available()) {
    char ch = Serial.read();
    if (ch != '\n') { if (n < sizeof l - 1) l[n++] = ch; continue; }
    l[n] = 0; n = 0;
    traiter(l);
    Serial.printf("%s libre=%d\n", carEtat->getValue().c_str(), prefs.getString("tel", "").isEmpty());
  }
}

// ---------- Bouton de secours : arrête le réveil, sinon allume ou éteint ----------
void lireBouton() {
  static bool avant = HIGH;
  static uint32_t dernier = 0;
  bool b = digitalRead(PIN_BOUTON);
  if (b != avant && millis() - dernier > 50) {
    dernier = millis();
    avant = b;
    if (b == LOW) {
      if (reveilActif >= 0 || debutDemo) arreterReveil(false);
      else { reg.on = !reg.on; dureeDodo = 0; changer(); }
      publierEtat();
    }
  }
}

// ---------- Mise à jour par le Wi-Fi ----------
// La nouvelle version est gardée seulement si elle tourne 30 s. Sinon la carte reprend l'ancienne au démarrage suivant.
extern "C" bool verifyRollbackLater() { return true; }

void verifierMaj() {
  static uint32_t attendre = 60000, depuis = 0;
  static bool validee = false;
  if (!validee && millis() > 30000) { esp_ota_mark_app_valid_cancel_rollback(); validee = true; }
  if (millis() - depuis < attendre || WiFi.status() != WL_CONNECTED || !heureConnue()) return;
  // Lampe éteinte et rien en cours : l'installation dure environ 30 s et redémarre la carte.
  if (reg.on || debutNotif || debutDemo || dureeDodo) return;
  for (bool r : enCours) if (r) return;
  depuis = millis();
  attendre = 3600000;  // en cas d'échec, nouvel essai dans une heure

  NetworkClientSecure client;
  client.useBuiltinCACertBundle();
  JsonDocument d;
  {
    HTTPClient http;
    http.setFollowRedirects(HTTPC_STRICT_FOLLOW_REDIRECTS);
    http.setTimeout(8000);
    int code = http.begin(client, DEPOT "version.json") ? http.GET() : 0;
    Serial.printf("maj : reponse %d, memoire libre %u\n", code, ESP.getFreeHeap());
    if (code != 200 || deserializeJson(d, http.getString())) return;
    http.end();
  }
  attendre = 24 * 3600000UL;
  if ((d["version"] | 0) <= VERSION) return;
  if (aSauver) sauver();
  httpUpdate.setFollowRedirects(HTTPC_STRICT_FOLLOW_REDIRECTS);
  httpUpdate.update(client, DEPOT "lampe.bin");  // redémarre si tout s'est bien passé
  Serial.printf("maj : %s\n", httpUpdate.getLastErrorString().c_str());
  attendre = 3600000;
}

void setup() {
  Serial.begin(115200);
  pinMode(PIN_BOUTON, INPUT_PULLUP);
#if RUBAN_3_FILS
  ruban.begin();
#else
  for (int p : {PIN_R, PIN_G, PIN_B}) ledcAttach(p, 5000, 12);
#endif
  setenv("TZ", FUSEAU, 1);
  tzset();
  prefs.begin("lampe");
  charger();
  file = xQueueCreate(8, TAILLE_MSG);
  fileSon = xQueueCreate(1, TAILLE_MSG);
  demarrerBluetooth();
  demarrerWifi();
  publierEtat();
  Serial.println("Lampe prete");
}

void loop() {
  static char msg[TAILLE_MSG];
  static uint32_t seconde = 0;
  while (xQueueReceive(file, msg, 0)) traiter(msg);
  if (xQueueReceive(fileSon, msg, 0)) traiter(msg);
  lireBouton();
  lireUsb();
  static bool pose = false;
  if (!pose && millis() > 10000) { pose = true; prefs.putUChar("branche", 0); }
  if (millis() - seconde >= 1000) { seconde = millis(); verifierReveils(); verifierCoucher(); verifierMaj(); }
  if (aSauver && millis() - aSauver > 2000) sauver();  // évite d'user la mémoire quand on bouge un curseur
  dessiner();
  delay(15);
}
