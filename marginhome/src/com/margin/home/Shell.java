package com.margin.home;

import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** 极简 shell 工具：需要 root 的命令走 su -c，不需要的直接 sh -c。 */
public final class Shell {

    private static final String TAG = "Shell";

    private Shell() { }

    /** 同步执行，最多等 6 秒；返回是否成功。 */
    public static boolean exec(String cmd, boolean needRoot) {
        Process p = null;
        try {
            String[] argv = needRoot
                    ? new String[]{"su", "-c", cmd}
                    : new String[]{"sh", "-c", cmd};
            p = new ProcessBuilder(argv).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append(' ');
            boolean done = p.waitFor() == 0;
            if (!sb.toString().trim().isEmpty()) {
                Log.i(TAG, "exec(" + cmd + ") -> " + sb.toString().trim());
            }
            return done;
        } catch (Throwable t) {
            Log.w(TAG, "exec failed: " + cmd, t);
            return false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
        }
    }
}
