package com.icy.soup.util;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

/** Colours and number / time formatting. */
public final class CC {

    private CC() {
    }

    public static String t(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    public static List<String> t(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) out.add(t(line));
        return out;
    }

    public static String strip(String s) {
        return ChatColor.stripColor(t(s));
    }

    public static void send(CommandSender to, String s) {
        if (s != null && !s.isEmpty()) to.sendMessage(t(s));
    }

    /** 12500 -> "12,500" */
    public static String number(long n) {
        String s = Long.toString(n);
        int first = n < 0 ? 1 : 0;
        if (s.length() - first <= 3) return s;
        StringBuilder sb = new StringBuilder(s);
        for (int i = s.length() - 3; i > first; i -= 3) sb.insert(i, ',');
        return sb.toString();
    }

    /** 1500, 1,500, 1.5k or 2m; throws NumberFormatException for anything else. */
    public static long amount(String s) {
        String n = s.replace(",", "").toLowerCase(java.util.Locale.ROOT);
        long unit = n.endsWith("k") ? 1_000 : n.endsWith("m") ? 1_000_000 : 1;
        if (unit == 1) return Long.parseLong(n);
        try {
            return new java.math.BigDecimal(n.substring(0, n.length() - 1)).multiply(java.math.BigDecimal.valueOf(unit)).longValueExact();
        } catch (ArithmeticException e) { // 1.23456k
            throw new NumberFormatException(s);
        }
    }

    /** Seconds left, rounded up, as 00:15. */
    public static String clock(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        return (s < 600 ? "0" : "") + s / 60 + (s % 60 < 10 ? ":0" : ":") + s % 60;
    }

    /** Seconds left, rounded up, as 45s or 1m 5s. */
    public static String words(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        return s < 60 ? s + "s" : (s / 60) + "m" + (s % 60 == 0 ? "" : " " + s % 60 + "s");
    }
}
