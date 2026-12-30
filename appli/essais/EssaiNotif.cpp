// La notif doit se voir par-dessus tout. Compilation : cl /std:c++20 /EHsc EssaiNotif.cpp
#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include "../../lampe_carte/effets.h"
static float total(Couleur c) { return c.r + c.g + c.b; }
int main() {
  int cas = 0;
  const uint32_t teintes[] = {0xFFB46B, 0xFFFFFF, 0x25D366, 0xFF0000, 0x0000FF};
  for (int mode = 0; mode < 5; mode++) for (uint32_t base : teintes) for (uint32_t coul : teintes)
  for (int lum : {0, 1, 10, 60, 100})   // 0 : éteinte. 1 et 10 : veilleuse presque finie
  for (int appel = 0; appel < 2; appel++) for (int rappel = 0; rappel < 2; rappel++) {
    float force = std::max(.45f, lum / 100.f);
    Couleur c = depuisRgb(coul);
    float haut[2][3] = {}, bas[2][3] = {{9, 9, 9}, {9, 9, 9}};
    bool rappelVu = rappel && !appel;
    for (uint32_t e = 0; e < 80000; e += 15) {
      Couleur px[3], avant[3];
      for (int i = 0; i < 3; i++) avant[i] = px[i] = fois(effet(mode, e, i, depuisRgb(base)), lum / 100.f);
      bool enCours = notification(e, appel, rappel, c, force, px, 3);
      uint32_t duree = appel ? 60000 : 3600;
      if (enCours != (e < duree || rappelVu)) { printf("ECHEC fin\n"); return 1; }
      int z = e < duree ? 0 : 1;
      uint32_t t = z ? (e - duree) % 10000 : e;
      for (int i = 0; i < 3; i++) {
        if (z && (!rappelVu || t < 8000)) { if (total(px[i]) != total(avant[i])) { printf("ECHEC lumiere modifiee\n"); return 1; } continue; }
        if (z ? t < 8200 || t > 9800 : t < 200 || t > duree - 200) continue;
        haut[z][i] = std::max(haut[z][i], total(px[i]) / total(c)); bas[z][i] = std::min(bas[z][i], total(px[i]) / total(c));
      }
    }
    for (int i = 0; i < 3; i++) {
      if (haut[0][i] < force * .98f || bas[0][i] > force * .02f) { printf("ECHEC mode %d lum %d\n", mode, lum); return 1; }
      if (rappelVu && haut[1][i] < force * .48f) { printf("ECHEC rappel\n"); return 1; }
    }
    cas++;
  }
  printf("%d cas : la notif passe devant, puis la lumiere revient\n", cas);
}
