package com.emperorunknown.bikeroute;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Notification listener for media controls and dashboard notification previews. */
public class MediaAccessService extends NotificationListenerService {
    private static volatile String latestTitle = "No notifications yet";
    private static volatile String latestText = "Phone alerts will appear here";

    public static String[] getLatestNotification() {
        return new String[]{latestTitle, latestText};
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getPackageName().equals(getPackageName())) return;
        Notification notification = sbn.getNotification();
        if (notification == null || (notification.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
        Bundle extras = notification.extras;
        if (extras == null) return;
        CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (body == null || body.length() == 0) body = extras.getCharSequence(Notification.EXTRA_TEXT);
        String safeTitle = title == null ? "New notification" : title.toString().trim();
        String safeBody = body == null ? "" : body.toString().trim();
        if (safeTitle.isEmpty() && safeBody.isEmpty()) return;
        latestTitle = safeTitle.isEmpty() ? "New notification" : safeTitle;
        latestText = safeBody.isEmpty() ? sbn.getPackageName() : safeBody;
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) { }
}