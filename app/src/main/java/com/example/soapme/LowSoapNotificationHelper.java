package com.example.soapme;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.util.Locale;

final class LowSoapNotificationHelper {

    static final String CHANNEL_ID = "low_soap_alert";
    static final int NOTIFICATION_ID = 1001;

    private static final String PREFS_NAME = "soap_me_notification_prefs";
    private static final String KEY_ALERT_ACTIVE = "low_soap_alert_active";
    private static final String KEY_PERCENT = "percent_remaining";
    private static final String KEY_FLUID_OZ = "fluid_remaining_oz";
    private static final String KEY_TOTAL_PUMPS = "total_pumps";
    private static final String KEY_PUMPS_REMAINING = "pumps_remaining";

    private LowSoapNotificationHelper() {
    }

    static void createNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Low Soap Alerts",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Persistent alert when soap level is critically low");
            channel.enableVibration(true);

            NotificationManager mgr = context.getSystemService(NotificationManager.class);
            if (mgr != null) {
                mgr.createNotificationChannel(channel);
            }
        }
    }

    static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    static boolean showOrUpdateNotification(
            Context context,
            float percentRemaining,
            float fluidRemainingOz,
            int totalPumps,
            int pumpsRemaining,
            boolean alertUser) {

        saveAlertState(context, true, percentRemaining, fluidRemainingOz, totalPumps, pumpsRemaining);

        if (!hasNotificationPermission(context)) {
            return false;
        }

        Intent tapIntent = new Intent(context, MainActivity.class);
        tapIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tapPendingIntent = PendingIntent.getActivity(
                context,
                0,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent deleteIntent = new Intent(context, LowSoapDeleteReceiver.class);
        PendingIntent deletePendingIntent = PendingIntent.getBroadcast(
                context,
                0,
                deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Low Soap Alert")
                .setContentText(String.format(Locale.US,
                        "Soap level is at %.1f%% (%.2f oz remaining). Time to refill!",
                        percentRemaining, fluidRemainingOz))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(String.format(Locale.US,
                        "Your SoapTracker reports only %.1f%% soap remaining (%.2f oz).\n"
                                + "Total pumps used: %d. Estimated pumps left: %d.\n"
                                + "Refill and tap Reset in SoapMe to clear this alert.",
                        percentRemaining, fluidRemainingOz, totalPumps, pumpsRemaining)))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(tapPendingIntent)
                .setDeleteIntent(deletePendingIntent)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(!alertUser)
                .setWhen(System.currentTimeMillis());

        Notification notification = builder.build();

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification);
        return true;
    }

    static void repostIfStillActive(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ALERT_ACTIVE, false)) {
            return;
        }
        float percent = prefs.getFloat(KEY_PERCENT, 0f);
        float fluidOz = prefs.getFloat(KEY_FLUID_OZ, 0f);
        int totalPumps = prefs.getInt(KEY_TOTAL_PUMPS, 0);
        int pumpsRemaining = prefs.getInt(KEY_PUMPS_REMAINING, 0);

        showOrUpdateNotification(context, percent, fluidOz, totalPumps, pumpsRemaining, false);
    }

    static void dismiss(Context context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ALERT_ACTIVE, false)
                .apply();
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    }

    private static void saveAlertState(
            Context context,
            boolean active,
            float percentRemaining,
            float fluidRemainingOz,
            int totalPumps,
            int pumpsRemaining) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ALERT_ACTIVE, active)
                .putFloat(KEY_PERCENT, percentRemaining)
                .putFloat(KEY_FLUID_OZ, fluidRemainingOz)
                .putInt(KEY_TOTAL_PUMPS, totalPumps)
                .putInt(KEY_PUMPS_REMAINING, pumpsRemaining)
                .apply();
    }
}