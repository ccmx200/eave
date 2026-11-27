package com.margin.home;

import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;

import java.util.List;

/** 借助通知使用权读取当前媒体会话，供面板显示与播放/暂停。 */
public class MediaListener extends NotificationListenerService {

    @Override public void onListenerConnected() { }

    /** 取当前会话：优先正在播放的，否则取第一个。未授权时返回 null。 */
    public static MediaController current(Context c) {
        try {
            MediaSessionManager mgr = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mgr == null) return null;
            List<MediaController> list = mgr.getActiveSessions(new ComponentName(c, MediaListener.class));
            MediaController first = null;
            for (MediaController mc : list) {
                if (first == null) first = mc;
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
            return first;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean toggle(Context c) {
        MediaController mc = current(c);
        if (mc == null) return false;
        try {
            PlaybackState ps = mc.getPlaybackState();
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                mc.getTransportControls().pause();
            } else {
                mc.getTransportControls().play();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
