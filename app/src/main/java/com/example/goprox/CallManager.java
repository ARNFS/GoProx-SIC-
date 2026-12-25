
package com.example.goprox;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

public class CallManager {

    private static volatile CallManager instance;

    private ListenerRegistration listener;
    private FirebaseAuth.AuthStateListener authStateListener;

    private volatile boolean isInCall = false;
    private volatile boolean isPaused = false;

    private volatile Context appContext;

    private String listeningUid;
    private String pendingIncomingCallId;

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private CallManager() {
    }

    public static CallManager getInstance() {

        if (instance == null) {

            synchronized (CallManager.class) {

                if (instance == null) {
                    instance = new CallManager();
                }
            }
        }

        return instance;
    }

    public synchronized void startListening(Context context) {

        if (context == null) {
            return;
        }

        appContext = context.getApplicationContext();

        FirebaseAuth auth = FirebaseAuth.getInstance();

        if (authStateListener != null) {

            auth.removeAuthStateListener(authStateListener);

            authStateListener = null;
        }

        authStateListener = firebaseAuth -> {

            FirebaseUser user = firebaseAuth.getCurrentUser();

            if (user == null) {

                android.util.Log.d(
                        "CallManager",
                        "No authenticated user"
                );

                synchronized (CallManager.this) {
                    removeCallDocumentListener();
                    listeningUid = null;
                    pendingIncomingCallId = null;
                }

                return;
            }

            String uid = user.getUid();

            synchronized (CallManager.this) {

                if (!uid.equals(listeningUid)) {

                    android.util.Log.d(
                            "CallManager",
                            "Authentication ready: " + uid
                    );

                    startCallDocumentListener(uid);
                }
            }
        };

        auth.addAuthStateListener(authStateListener);

        FirebaseUser currentUser = auth.getCurrentUser();

        if (currentUser != null) {

            startCallDocumentListener(currentUser.getUid());
        }
    }

    private synchronized void startCallDocumentListener(String uid) {

        if (uid == null
                || uid.trim().isEmpty()
                || appContext == null) {

            return;
        }

        if (uid.equals(listeningUid) && listener != null) {
            return;
        }

        removeCallDocumentListener();

        listeningUid = uid;
        pendingIncomingCallId = null;

        android.util.Log.d(
                "CallManager",
                "Listening to /calls/" + uid
        );

        listener = FirebaseFirestore.getInstance()
                .collection("calls")
                .document(uid)
                .addSnapshotListener((snapshot, error) -> {

                    if (error != null) {

                        android.util.Log.e(
                                "CallManager",
                                "Call listener error",
                                error
                        );

                        return;
                    }

                    if (snapshot == null) {
                        return;
                    }

                    if (isPaused || isInCall) {
                        return;
                    }

                    FirebaseUser currentUser =
                            FirebaseAuth.getInstance().getCurrentUser();

                    if (currentUser == null
                            || !uid.equals(currentUser.getUid())
                            || !uid.equals(listeningUid)) {

                        return;
                    }

                    if (!snapshot.exists()) {

                        clearPendingCall();

                        return;
                    }

                    String status =
                            snapshot.getString("status");

                    String callId =
                            snapshot.getString("callId");

                    if (!"ringing".equals(status)) {

                        clearPendingCall();

                        android.util.Log.d(
                                "CallManager",
                                "Call is no longer ringing"
                        );

                        return;
                    }

                    if (callId == null
                            || callId.trim().isEmpty()) {

                        android.util.Log.w(
                                "CallManager",
                                "Incoming call has no callId"
                        );

                        return;
                    }

                    if (callId.equals(pendingIncomingCallId)) {
                        return;
                    }

                    handleIncomingCall(uid, snapshot);
                });
    }

    private synchronized void handleIncomingCall(
            String expectedUid,
            DocumentSnapshot snapshot
    ) {

        if (snapshot == null
                || appContext == null
                || isPaused
                || isInCall
                || !expectedUid.equals(listeningUid)) {

            return;
        }

        String callId =
                snapshot.getString("callId");

        String callerId =
                snapshot.getString("callerId");

        String calleeId =
                snapshot.getString("calleeId");

        String callerName =
                snapshot.getString("callerName");

        String callerPhotoUrl =
                snapshot.getString("callerPhotoUrl");

        String channelName =
                snapshot.getString("channelName");

        String serviceTitle =
                snapshot.getString("serviceTitle");

        if (callId == null
                || callerId == null
                || calleeId == null
                || channelName == null) {

            android.util.Log.w(
                    "CallManager",
                    "Incoming call has incomplete data"
            );

            return;
        }

        if (!calleeId.equals(expectedUid)
                || callerId.equals(expectedUid)
                || callerId.trim().isEmpty()
                || !channelName.equals(callId)) {

            android.util.Log.w(
                    "CallManager",
                    "Incoming call validation failed"
            );

            return;
        }

        if (callId.equals(pendingIncomingCallId)) {
            return;
        }

        pendingIncomingCallId = callId;

        Context context = appContext;

        Intent intent = new Intent(
                context,
                IncomingCallActivity.class
        );

        intent.putExtra("callId", callId);
        intent.putExtra("callerId", callerId);

        intent.putExtra(
                "callerName",
                callerName != null ? callerName : "Unknown"
        );

        intent.putExtra(
                "callerPhotoUrl",
                callerPhotoUrl != null ? callerPhotoUrl : ""
        );

        intent.putExtra("channelName", channelName);

        intent.putExtra(
                "serviceTitle",
                serviceTitle != null ? serviceTitle : ""
        );

        intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
        );

        android.util.Log.d(
                "CallManager",
                "Incoming call validated: " + callId
        );

        mainHandler.post(() -> {

            try {

                if (isPaused || isInCall) {
                    clearPendingCall(callId);
                    return;
                }

                FirebaseUser currentUser =
                        FirebaseAuth.getInstance().getCurrentUser();

                if (currentUser == null
                        || !expectedUid.equals(currentUser.getUid())) {

                    clearPendingCall(callId);
                    return;
                }

                context.startActivity(intent);

                android.util.Log.d(
                        "CallManager",
                        "IncomingCallActivity launched"
                );

            } catch (Exception error) {

                clearPendingCall(callId);

                android.util.Log.e(
                        "CallManager",
                        "Failed to launch IncomingCallActivity",
                        error
                );
            }
        });
    }

    private synchronized void clearPendingCall() {
        pendingIncomingCallId = null;
    }

    private synchronized void clearPendingCall(String callId) {

        if (callId != null
                && callId.equals(pendingIncomingCallId)) {

            pendingIncomingCallId = null;
        }
    }

    private synchronized void removeCallDocumentListener() {

        if (listener != null) {

            try {
                listener.remove();

            } catch (Exception error) {

                android.util.Log.e(
                        "CallManager",
                        "Failed to remove Firestore listener",
                        error
                );
            }

            listener = null;
        }
    }

    public synchronized void pauseListening() {

        isPaused = true;

        android.util.Log.d(
                "CallManager",
                "Call listening paused"
        );
    }

    public synchronized void resumeListening() {

        isPaused = false;

        android.util.Log.d(
                "CallManager",
                "Call listening resumed"
        );
    }

    public void setInCall(boolean inCall) {

        isInCall = inCall;

        if (!inCall) {
            clearPendingCall();
        }
    }

    public boolean isInCall() {
        return isInCall;
    }

    public synchronized void stopListening() {

        removeCallDocumentListener();

        listeningUid = null;
        pendingIncomingCallId = null;

        android.util.Log.d(
                "CallManager",
                "Call document listener stopped"
        );
    }
}
