// Calculs d'heure, sans matériel. Les static_assert en bas les testent à chaque compilation.
#pragma once

constexpr long JOUR = 86400L, SEMAINE = 7 * JOUR;
constexpr long MAINTIEN = 30 * 60;  // la lampe reste allumée 30 min après l'heure du réveil

struct Reveil {
  bool on;
  int h, m;
  int jours;  // bit 0 = lundi ... bit 6 = dimanche ; 0 = une seule fois
  int duree;  // minutes de montée avant l'heure
};

// Secondes écoulées depuis le début de la montée, ou -1 si le réveil n'est pas en cours.
// t = secondes depuis lundi 00:00.
constexpr long avanceeReveil(const Reveil &r, long t) {
  if (!r.on) return -1;
  int jours = r.jours ? r.jours : 0x7F;
  long montee = r.duree * 60L;
  for (int j = 0; j < 7; j++) {
    if (!(jours & (1 << j))) continue;
    long debut = j * JOUR + r.h * 3600L + r.m * 60L - montee;
    long ecoule = ((t - debut) % SEMAINE + SEMAINE) % SEMAINE;
    if (ecoule < montee + MAINTIEN) return ecoule;
  }
  return -1;
}

// Plage horaire en minutes, qui peut passer minuit.
constexpr bool dansPlage(int maintenant, int de, int a) {
  return de <= a ? (maintenant >= de && maintenant < a) : (maintenant >= de || maintenant < a);
}

// Extinction programmée, regardée à chaque changement de minute : la lumière baisse les 10 dernières minutes, puis s'éteint à l'heure.
constexpr int BAISSE = 10;
enum Coucher { RIEN, BAISSER, ETEINDRE };
constexpr Coucher coucher(int maintenant, int heure) {
  return maintenant == heure ? ETEINDRE : maintenant == (heure + 1440 - BAISSE) % 1440 ? BAISSER : RIEN;
}
static_assert(coucher(23 * 60, 23 * 60) == ETEINDRE && coucher(22 * 60 + 50, 23 * 60) == BAISSER);
static_assert(coucher(23 * 60 + 55, 5) == BAISSER && coucher(0, 0) == ETEINDRE && coucher(1430, 0) == BAISSER);
static_assert(coucher(22 * 60 + 55, 23 * 60) == RIEN && coucher(23 * 60 + 1, 23 * 60) == RIEN);

constexpr Reveil TEST_LUNDI{true, 7, 0, 0b0000001, 30};   // lundi 7h00
constexpr Reveil TEST_MINUIT{true, 0, 10, 0b0000001, 30};  // lundi 0h10 : la montée commence dimanche soir
static_assert(avanceeReveil(TEST_LUNDI, 6 * 3600L + 29 * 60) == -1);
static_assert(avanceeReveil(TEST_LUNDI, 6 * 3600L + 30 * 60) == 0);
static_assert(avanceeReveil(TEST_LUNDI, 7 * 3600L) == 1800);
static_assert(avanceeReveil(TEST_LUNDI, 7 * 3600L + 1800) == -1);
static_assert(avanceeReveil(TEST_LUNDI, JOUR + 7 * 3600L) == -1);
static_assert(avanceeReveil(TEST_MINUIT, SEMAINE - 1200) == 0);
static_assert(avanceeReveil(Reveil{true, 7, 0, 0, 30}, 3 * JOUR + 7 * 3600L) == 1800);
static_assert(avanceeReveil(Reveil{false, 7, 0, 0, 30}, 7 * 3600L) == -1);
static_assert(dansPlage(23 * 60, 22 * 60, 7 * 60) && dansPlage(60, 22 * 60, 7 * 60));
static_assert(!dansPlage(12 * 60, 22 * 60, 7 * 60) && !dansPlage(7 * 60, 22 * 60, 7 * 60));
