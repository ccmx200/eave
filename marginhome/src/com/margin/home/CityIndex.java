package com.margin.home;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地城市库：用和风官方 GitHub 的城市列表（China-City-List）打成的 TSV，
 * 3577 个城市，带 Location ID 和经纬度，搜索不用联网。
 */
public final class CityIndex {

    private static final String TAG = "CityIndex";
    private static final String ASSET = "cities.tsv";

    /** code, name, adm1, adm2, lat, lon */
    private static final List<String[]> ROWS = new ArrayList<String[]>();
    private static volatile boolean loaded = false;
    private static Context appCtx;

    private CityIndex() { }

    public static void init(Context c) {
        appCtx = c.getApplicationContext();
    }

    private static void ensureLoaded() {
        if (loaded || appCtx == null) return;
        synchronized (ROWS) {
            if (loaded) return;
            long t0 = System.currentTimeMillis();
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        appCtx.getAssets().open(ASSET), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t");
                    if (p.length >= 6) ROWS.add(p);
                }
                r.close();
                Log.i(TAG, "cities loaded: " + ROWS.size() + " in "
                        + (System.currentTimeMillis() - t0) + "ms");
            } catch (Throwable t) {
                Log.w(TAG, "load failed", t);
            }
            loaded = true;
        }
    }

    /**
     * 搜索：中文名 / 拼音（EN 名）/ 省市区县都能匹配。
     * 排序：完全匹配 > 前缀 > 包含。
     * 返回 [name, code, lat, lon, adm1, adm2]，与 ConfigServer 的旧格式一致。
     */
    public static List<String[]> search(String q, int limit) {
        List<String[]> out = new ArrayList<String[]>();
        if (q == null) return out;
        final String raw = q.trim();
        if (raw.isEmpty()) return out;
        final String query = raw.toLowerCase(java.util.Locale.US).replace(" ", "");
        ensureLoaded();

        List<int[]> hits = new ArrayList<int[]>();
        synchronized (ROWS) {
            for (int i = 0; i < ROWS.size(); i++) {
                String[] row = ROWS.get(i);
                String name = row[1];
                String adm1 = row[2];
                String adm2 = row[3];
                String nameEn = row.length > 6 ? row[6].replace(" ", "") : "";
                String adm1En = row.length > 7 ? row[7].replace(" ", "") : "";
                String adm2En = row.length > 8 ? row[8].replace(" ", "") : "";

                int score = 0;
                if (name.equals(raw)) score = 100;
                else if (name.startsWith(raw)) score = 80;
                else if (name.contains(raw)) score = 60;
                else if (adm2.equals(raw)) score = 50;
                else if (adm2.startsWith(raw)) score = 45;
                else if (adm1.startsWith(raw)) score = 30;
                else if (adm1.contains(raw) || adm2.contains(raw)) score = 20;

                if (score == 0 && !nameEn.isEmpty()) {
                    if (nameEn.equals(query)) score = 95;
                    else if (nameEn.startsWith(query)) score = 75;
                    else if (nameEn.contains(query)) score = 55;
                    else if (adm2En.equals(query)) score = 48;
                    else if (adm1En.startsWith(query)) score = 28;
                    else if (adm1En.contains(query) || adm2En.contains(query)) score = 18;
                }
                if (score > 0) hits.add(new int[]{score, i});
            }
        }
        java.util.Collections.sort(hits, new java.util.Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) {
                return b[0] - a[0];
            }
        });
        synchronized (ROWS) {
            for (int k = 0; k < hits.size() && out.size() < limit; k++) {
                String[] row = ROWS.get(hits.get(k)[1]);
                out.add(new String[]{row[1], row[0], row[4], row[5], row[2], row[3]});
            }
        }
        return out;
    }
}
