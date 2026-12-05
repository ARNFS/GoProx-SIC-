
package com.example.goprox;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.Collections;

public final class FCMTokenManager {

    private static final String TAG = "FCMTokenManager";

    private FCMTokenManager() {
        // Utility class.
    }

    public static void syncToken() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();

        if (user == null) {
            Log.d(TAG, "Token sync skipped: no signed-in user.");
            return;
        }

        final String uid = user.getUid();

        FirebaseMessaging.getInstance().getToken()
                .addOnSuccessListener(token -> {
                    if (token == null || token.trim().isEmpty()) {
                        Log.e(TAG, "FCM returned an empty token.");
                        return;
                    }

                    FirebaseFirestore.getInstance()
                            .collection("users")
                            .document(uid)
                            .collection("private")
                            .document("device")
                            .set(Collections.singletonMap("fcmToken", token))
                            .addOnSuccessListener(unused ->
                                    Log.d(TAG, "FCM token synced successfully."))
                            .addOnFailureListener(error ->
                                    Log.e(TAG, "Failed to save FCM token.", error));
                })
                .addOnFailureListener(error ->
                        Log.e(TAG, "Failed to retrieve FCM token.", error));
    }
}
