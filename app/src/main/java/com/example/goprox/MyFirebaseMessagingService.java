
package com.example.goprox;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Collections;
import java.util.Map;

public class MyFirebaseMessagingService extends FirebaseMessagingService {

    private static final String TAG = "GoProxFCM";

    private static final String CHANNEL_ID = "incoming_calls";
    private static final String CHANNEL_NAME = "Incoming calls";

    // Must match the type sent by the Cloud Function.
    private static final String CALL_TYPE = "call";

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();

        if (user == null) {
            Log.d(TAG, "Token refreshed while no user is signed in.");
            return;
        }

        String uid = user.getUid();

        FirebaseFirestore.getInstance()
                .collection("users")
                .document(uid)
                .collection("private")
                .document("device")
                .set(Collections.singletonMap("fcmToken", token))
                .addOnSuccessListener(unused ->
                        Log.d(TAG, "Refreshed FCM token saved."))
                .addOnFailureListener(error ->
                        Log.e(TAG, "Failed to save refreshed FCM token.", error));
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        super.onMessageReceived(message);

        Map<String, String> data = message.getData();

        if (data.isEmpty()) {
            Log.w(TAG, "Received FCM message without data.");
            return;
        }

        String type = data.get("type");

        if (!CALL_TYPE.equals(type)) {
            Log.d(TAG, "Ignoring unsupported FCM message type: " + type);
            return;
        }

        String callId = data.get("callId");
        String callerId = data.get("callerId");
        String callerName = data.get("callerName");
        String callerPhotoUrl = data.get("callerPhotoUrl");
        String channelName = data.get("channelName");
        String serviceTitle = data.get("serviceTitle");

        if (isEmpty(callId)
                || isEmpty(callerId)
                || isEmpty(channelName)) {
            Log.e(TAG, "Incoming call message is missing required fields.");
            return;
        }

        showIncomingCallNotification(
                callId,
                callerId,
                callerName,
                callerPhotoUrl,
                channelName,
                serviceTitle
        );
    }

    private void showIncomingCallNotification(
            String callId,
            String callerId,
            String callerName,
            String callerPhotoUrl,
            String channelName,
            String serviceTitle
    ) {
        createNotificationChannel();

        Intent incomingIntent = new Intent(
                this,
                IncomingCallActivity.class
        );

        incomingIntent.setAction("com.example.goprox.INCOMING_CALL");
        incomingIntent.setData(
                Uri.parse("goprox://incoming-call/" + Uri.encode(callId))
        );

        incomingIntent.putExtra("callId", callId);
        incomingIntent.putExtra("callerId", callerId);
        incomingIntent.putExtra("callerName", callerName);
        incomingIntent.putExtra("callerPhotoUrl", callerPhotoUrl);
        incomingIntent.putExtra("channelName", channelName);
        incomingIntent.putExtra("serviceTitle", serviceTitle);

        incomingIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        PendingIntent fullScreenPendingIntent = PendingIntent.getActivity(
                this,
                callId.hashCode(),
                incomingIntent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE
        );

        String displayName = isEmpty(callerName)
                ? "Unknown caller"
                : callerName;

        String contentText = isEmpty(serviceTitle)
                ? "Incoming GoProx call"
                : "Call about: " + serviceTitle;

        Notification notification = new NotificationCompat.Builder(
                this,
                CHANNEL_ID
        )
                .setSmallIcon(R.drawable.ic_stat_goprox)
                .setContentTitle(displayName)
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setContentIntent(fullScreenPendingIntent)
                .setVibrate(new long[]{0, 500, 300, 500})
                .build();

        notification.flags |= Notification.FLAG_INSISTENT;

        NotificationManager notificationManager =
                (NotificationManager) getSystemService(NOTIFICATION_SERVICE);

        if (notificationManager == null) {
            Log.e(TAG, "NotificationManager is unavailable.");
            return;
        }

        try {
            notificationManager.notify(
                    callId.hashCode(),
                    notification
            );

            Log.d(TAG, "Incoming call notification posted.");

        } catch (SecurityException error) {
            Log.e(TAG, "Notification permission is unavailable.", error);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }

        NotificationManager notificationManager =
                getSystemService(NotificationManager.class);

        if (notificationManager == null) {
            return;
        }

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
        );

        channel.setDescription("Notifications for incoming GoProx calls.");
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        channel.setVibrationPattern(new long[]{0, 500, 300, 500});
        channel.enableVibration(true);

        notificationManager.createNotificationChannel(channel);
    }

    private boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
