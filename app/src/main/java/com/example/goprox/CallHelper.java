
package com.example.goprox;

import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Map;

public class CallHelper {

    public static void startCall(
            Activity activity,
            String otherUserId,
            String otherUserName,
            String serviceTitle
    ) {
        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()
                || otherUserId == null
                || otherUserId.trim().isEmpty()) {
            return;
        }

        FirebaseUser user =
                FirebaseAuth.getInstance().getCurrentUser();

        if (user == null) {
            showError(activity, "Authentication required");
            return;
        }

        String currentUserId = user.getUid();

        if (otherUserId.equals(currentUserId)) {
            showError(activity, "You cannot call yourself");
            return;
        }

        CallManager manager = CallManager.getInstance();

        if (manager.isInCall()) {
            showError(activity, "Already in a call");
            return;
        }

        manager.pauseListening();
        manager.setInCall(true);

        String channelName =
                currentUserId.compareTo(otherUserId) < 0
                        ? currentUserId + "_" + otherUserId
                        : otherUserId + "_" + currentUserId;

        String myName = user.getDisplayName();

        if (myName == null || myName.trim().isEmpty()) {
            myName = "User";
        }

        String finalServiceTitle =
                serviceTitle != null ? serviceTitle : "";

        String finalRemoteUserName =
                otherUserName != null && !otherUserName.trim().isEmpty()
                        ? otherUserName
                        : "User";

        Map<String, Object> incomingData = new HashMap<>();
        incomingData.put("callId", channelName);
        incomingData.put("callerId", currentUserId);
        incomingData.put("calleeId", otherUserId);
        incomingData.put("callerName", myName);
        incomingData.put("callerPhotoUrl", "");
        incomingData.put("channelName", channelName);
        incomingData.put("serviceTitle", finalServiceTitle);
        incomingData.put("status", "ringing");

        Map<String, Object> callerData = new HashMap<>();
        callerData.put("callId", channelName);
        callerData.put("callerId", currentUserId);
        callerData.put("calleeId", otherUserId);
        callerData.put("otherUserId", otherUserId);
        callerData.put("channelName", channelName);
        callerData.put("status", "calling");

        FirebaseFirestore db =
                FirebaseFirestore.getInstance();

        DocumentReference incomingRef =
                db.collection("calls").document(otherUserId);

        DocumentReference callerRef =
                db.collection("calls").document(currentUserId);

        db.runTransaction(transaction -> {

            // Do not overwrite an existing call.
            if (transaction.get(incomingRef).exists()) {
                throw new IllegalStateException(
                        "Recipient already has an active call"
                );
            }

            if (transaction.get(callerRef).exists()) {
                throw new IllegalStateException(
                        "Caller already has an active call"
                );
            }

            // Both documents are committed atomically.
            transaction.set(incomingRef, incomingData);
            transaction.set(callerRef, callerData);

            return null;

        }).addOnSuccessListener(unused -> {

            if (activity.isFinishing() || activity.isDestroyed()) {
                incomingRef.delete();
                callerRef.delete();
                manager.setInCall(false);
                manager.resumeListening();
                return;
            }

            try {
                Intent intent =
                        new Intent(activity, OutgoingCallActivity.class);

                intent.putExtra("channelName", channelName);
                intent.putExtra("currentUid", currentUserId);
                intent.putExtra("otherUserId", otherUserId);
                intent.putExtra("remoteUserName", finalRemoteUserName);
                intent.putExtra("serviceTitle", finalServiceTitle);

                activity.startActivity(intent);

            } catch (Exception e) {
                incomingRef.delete();
                callerRef.delete();

                manager.setInCall(false);
                manager.resumeListening();

                showError(activity, "Failed to open call screen");
            }

        }).addOnFailureListener(error -> {

            manager.setInCall(false);
            manager.resumeListening();

            showError(
                    activity,
                    "Failed to start call: " + error.getMessage()
            );
        });
    }

    private static void showError(Activity activity, String message) {
        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()) {
            return;
        }

        Toast.makeText(
                activity,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }
}
