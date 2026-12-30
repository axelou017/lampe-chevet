// Effets lumineux, sans matériel. L'appli (index.html) et simulation.html reprennent les mêmes formules.
#pragma once
#include <math.h>
#include <stdint.h>

struct Couleur { float r, g, b; };

constexpr Couleur BOUGIE{1, .58f, .2f};

inline Couleur depuisRgb(uint32_t c) { return {((c >> 16) & 255) / 255.f, ((c >> 8) & 255) / 255.f, (c & 255) / 255.f}; }
inline Couleur fois(Couleur c, float k) { return {c.r * k, c.g * k, c.b * k}; }
inline Couleur melange(Couleur a, Couleur b, float t) {
  return {a.r + (b.r - a.r) * t, a.g + (b.g - a.g) * t, a.b + (b.b - a.b) * t};
}

// Hasard doux entre 0 et 1, une nouvelle valeur tous les `pas` ms : rien ne se répète à l'oeil.
inline float hasard(uint32_t n, uint32_t graine) {
  uint32_t x = (n ^ (graine * 0x9E3779B1u)) * 0x85EBCA6Bu;
  x ^= x >> 13;
  x *= 0xC2B2AE35u;
  x ^= x >> 16;
  return x / 4294967296.f;
}
inline float bruit(uint32_t ms, uint32_t pas, uint32_t graine) {
  uint32_t n = ms / pas;
  float f = (float)(ms % pas) / pas, a = hasard(n, graine);
  return a + (hasard(n + 1, graine) - a) * f * f * (3 - 2 * f);
}

// Réaction au son. niveau et force de 0 à 1 : les temps forts gardent l'intensité choisie, les creux descendent.
constexpr float reaction(float niveau, float force) { return 1 - .92f * force * (1 - niveau); }
static_assert(reaction(1, 1) == 1 && reaction(0, 0) == 1 && reaction(0, 1) > .05f && reaction(0, 1) < .1f);
// Monte vite, redescend plus lentement : un battement se voit sans clignoter.
inline float suivreSon(float gain, float cible, float ms) { return gain + (cible - gain) * (1 - expf(-ms / (cible > gain ? 25 : 170))); }

// Couleur de la LED i à l'instant ms, avant l'intensité.
inline Couleur effet(int mode, uint32_t ms, int i, Couleur c) {
  constexpr float PI_F = 3.14159265f;
  if (mode == 1) {  // respiration : 2,4 s d'inspiration, 3,6 s d'expiration, léger décalage entre LED
    float p = ((ms + i * 180) % 6000) / 6000.f;
    float w = p < .4f ? .5f - .5f * cosf(PI_F * p / .4f) : .5f + .5f * cosf(PI_F * (p - .4f) / .6f);
    return fois(c, .25f + .75f * w);
  }
  if (mode == 2) {  // bougie : dérive lente, tremblement propre à chaque LED, coups de vent rares
    float vent = fmaxf(0, bruit(ms, 900, 9) - .7f) / .3f;
    float k = 1 - .16f * bruit(ms, 1700, 8) - .2f * bruit(ms, 170, i + 1) - .4f * vent * bruit(ms, 110, i + 11);
    float e = 1 + .7f * (1 - k);  // plus la flamme baisse, plus sa couleur se sature
    return fois({powf(c.r, e), powf(c.g, e), powf(c.b, e)}, k);
  }
  if (mode == 3) {  // arc-en-ciel : même puissance sur toutes les teintes, étalé sur le ruban
    float h = ((ms + i * 4000) % 30000) / 10000.f;
    int j = (int)h;
    float a = (h - j) * PI_F / 2, v[3] = {};
    v[j] = powf(fmaxf(0, cosf(a)), .909f);
    v[(j + 1) % 3] = powf(fmaxf(0, sinf(a)), .909f);
    return {v[0], v[1], v[2]};
  }
  if (mode == 4) {  // océan : une houle qui traverse le ruban, des remous, un peu d'écume sur les crêtes
    float houle = .5f + .5f * sinf(2 * PI_F * ((ms + i * 900) % 7000) / 7000.f);
    float m = .6f * houle + .4f * bruit(ms, 2300, i + 21);
    Couleur o = melange(melange({0, .22f, 1}, {0, .95f, .8f}, m), {.5f, 1, 1}, .6f * fmaxf(0, m - .75f) / .25f);
    return fois(o, .5f + .5f * m);
  }
  return c;
}

// Notification, e ms après son arrivée. Passe devant tout : la lumière en cours s'efface, sinon une couleur proche ne se verrait pas.
// Renvoie faux une fois terminée, sans toucher aux LED.
inline bool notification(uint32_t e, bool appel, bool rappel, Couleur c, float force, Couleur *px, int n) {
  constexpr uint32_t PULSE = 1200, APPEL = 60000;
  uint32_t duree = appel ? APPEL : 3 * PULSE, periode = appel ? 700 : PULSE;
  if (e >= duree) {
    if (appel || !rappel) return false;
    e = (e - duree) % 10000;  // rappel : une pulsation plus douce toutes les 10 s
    if (e < 8000) return true;
    e -= 8000; duree = periode = 2000; force *= .5f;
  }
  float fond = 1 - fminf(1, fminf(e, duree - e) / 200.f);
  float k = force * (.5f - .5f * cosf(2 * 3.14159265f * e / periode));
  for (int i = 0; i < n; i++) px[i] = {px[i].r * fond + c.r * k, px[i].g * fond + c.g * k, px[i].b * fond + c.b * k};
  return true;
}
