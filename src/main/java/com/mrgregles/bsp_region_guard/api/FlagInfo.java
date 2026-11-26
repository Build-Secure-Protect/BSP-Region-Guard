package com.mrgregles.bsp_region_guard.api;

/**
 * One registered flag, Region Guard's or another mod's, as {@code regions().flags()} lists it (SU-RG3, D192). API 10.
 *
 * @param name  the flag's name, as {@code /rg flag} takes it
 * @param kind  {@code state}, {@code boolean}, {@code string}, {@code string-set}, {@code int}, {@code double},
 *              {@code location}, {@code game-mode}, or {@code other} for a flag class of another mod
 * @param def   the default as text ({@code allow}, {@code deny}, ...); {@code build} for the build family (members
 *              may, others may not, unless set); empty when the flag has none
 * @param group the group the admin screen and {@code docs/FLAGS.md} show it under
 * @param about one line saying what it does
 * @param lists true when plots for sale, open areas and claims keep owner and member values for it (D164)
 */
public record FlagInfo(String name, String kind, String def, String group, String about, boolean lists) {
}
