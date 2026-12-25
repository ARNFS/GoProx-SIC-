
package com.example.goprox;

import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.Arrays;

public class OutgoingCallActivity extends AppCompatActivity {

    private static final int TIMEOUT_MS = 30_000;
    private static final long CLEANUP_DELAY_MS = 1_000L;

    private FirebaseFirestore db;
    private String currentUserId;
    private String otherUserId;
    private String channelName;
    private String remoteUserName;
    private String serviceTitle;

    private ListenerRegistration statusListener;
    private MediaPlayer dialTonePlayer;
    private Handler timeoutHandler;

    private volatile boolean callEnded = false;
    private boolean callOpened = false;
    private boolean cancelInProgress = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_outgoing_call);

        timeoutHandler = new Handler(Looper.getMainLooper());
        db = FirebaseFirestore.getInstance();

        Intent intent = getIntent();

        channelName = intent.getStringExtra("channelName");
        currentUserId = intent.getStringExtra("currentUid");
        otherUserId = intent.getStringExtra("otherUserId");
        remoteUserName = intent.getStringExtra("remoteUserName");
        serviceTitle = intent.getStringExtra("serviceTitle");

        if (!validateCallData()) {
            Toast.makeText(this, "Call data error", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setupViews();
        startDialTone();
        listenForStatus();

        timeoutHandler.postDelayed(() -> {
            if (!callEnded) {
                cancelCall();
            }
        }, TIMEOUT_MS);
    }

    private boolean validateCallData() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();

        if (user == null) {
            return false;
        }

        if (channelName == null || currentUserId == null || otherUserId == null) {
            return false;
        }

        if (channelName.trim().isEmpty()
                || currentUserId.trim().isEmpty()
                || otherUserId.trim().isEmpty()) {
            return false;
        }

        if (!user.getUid().equals(currentUserId)) {
            return false;
        }

        if (currentUserId.equals(otherUserId)) {
            return false;
        }

        String[] ids = {currentUserId, otherUserId};
        Arrays.sort(ids);

        String expectedChannel = ids[0] + "_" + ids[1];

        return expectedChannel.equals(channelName);
    }

    private void setupViews() {
        TextView tvName = findViewById(R.id.tvCalleeName);
        TextView tvService = findViewById(R.id.tvServiceTitle);
        ImageView ivPhoto = findViewById(R.id.ivCalleePhoto);
        ImageButton btnCancel = findViewById(R.id.btnCancelCall);

        if (tvName != null) {
            tvName.setText(
                    remoteUserName != null && !remoteUserName.trim().isEmpty()
                            ? remoteUserName
                            : "User"
            );
        }

        if (tvService != null) {
            tvService.setText(
                    serviceTitle != null ? serviceTitle : ""
            );
        }

        if (ivPhoto != null) {
            ivPhoto.setImageResource(R.drawable.ic_profile_placeholder);
        }

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> cancelCall());
        }
    }

    private void listenForStatus() {
        DocumentReference callerRef =
                db.collection("calls").document(currentUserId);

        statusListener = callerRef.addSnapshotListener((snap, error) -> {
            if (error != null || callEnded || snap == null) {
                return;
            }

            if (!snap.exists()) {
                handleCallFinished("Call ended");
                return;
            }

            if (!isExpectedCallerDocument(snap)) {
                handleCallFinished("Invalid call data");
                return;
            }

            String status = snap.getString("status");

            if ("accepted".equals(status)) {
                openAcceptedCall();

            } else if ("declined".equals(status)) {
                handleCallFinished("Call declined");

            } else if ("cancelled".equals(status)) {
                handleCallFinished("Call cancelled");
            }
        });
    }

    private boolean isExpectedCallerDocument(DocumentSnapshot snap) {
        String callerId = snap.getString("callerId");
        String calleeId = snap.getString("calleeId");
        String callId = snap.getString("callId");
        String documentChannel = snap.getString("channelName");
        String documentOtherUserId = snap.getString("otherUserId");

        return currentUserId.equals(callerId)
                && otherUserId.equals(calleeId)
                && otherUserId.equals(documentOtherUserId)
                && channelName.equals(callId)
                && channelName.equals(documentChannel);
    }

    private void openAcceptedCall() {
        if (callEnded || callOpened) {
            return;
        }

        callEnded = true;
        callOpened = true;

        stopDialTone();
        removeTimeout();
        removeStatusListener();

        if (isFinishing() || isDestroyed()) {
            return;
        }

        try {
            Intent intent = new Intent(this, CallActivity.class);

            intent.putExtra("channelName", channelName);
            intent.putExtra("currentUid", currentUserId);
            intent.putExtra("otherUserId", otherUserId);
            intent.putExtra("remoteUserName", remoteUserName);
            intent.putExtra("serviceTitle", serviceTitle);
            intent.putExtra("isCaller", true);

            startActivity(intent);
            finish();

        } catch (Exception e) {
            callOpened = false;

            CallManager.getInstance().setInCall(false);
            CallManager.getInstance().resumeListening();

            Toast.makeText(
                    this,
                    "Failed to open call",
                    Toast.LENGTH_SHORT
            ).show();

            finishActivitySafe();
        }
    }

    private void handleCallFinished(String message) {
        if (callEnded) {
            return;
        }

        callEnded = true;

        stopDialTone();
        removeTimeout();
        removeStatusListener();

        CallManager.getInstance().setInCall(false);
        CallManager.getInstance().resumeListening();

        if (message != null && !isFinishing() && !isDestroyed()) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }

        finishActivitySafe();
    }

    private void cancelCall() {
        if (callEnded || cancelInProgress) {
            return;
        }

        cancelInProgress = true;

        stopDialTone();
        removeTimeout();
        removeStatusListener();

        DocumentReference incomingRef =
                db.collection("calls").document(otherUserId);

        DocumentReference callerRef =
                db.collection("calls").document(currentUserId);

        db.runTransaction(transaction -> {
            DocumentSnapshot incoming = transaction.get(incomingRef);
            DocumentSnapshot caller = transaction.get(callerRef);

            if (!incoming.exists() || !caller.exists()) {
                return "missing";
            }

            String incomingStatus = incoming.getString("status");
            String callerStatus = caller.getString("status");

            String incomingCallId = incoming.getString("callId");
            String callerCallId = caller.getString("callId");

            String incomingCallerId = incoming.getString("callerId");
            String incomingCalleeId = incoming.getString("calleeId");

            String callerCallerId = caller.getString("callerId");
            String callerCalleeId = caller.getString("calleeId");

            String incomingChannel = incoming.getString("channelName");
            String callerChannel = caller.getString("channelName");

            boolean validIncoming =
                    currentUserId.equals(incomingCallerId)
                            && otherUserId.equals(incomingCalleeId)
                            && channelName.equals(incomingCallId)
                            && channelName.equals(incomingChannel);

            boolean validCaller =
                    currentUserId.equals(callerCallerId)
                            && otherUserId.equals(callerCalleeId)
                            && channelName.equals(callerCallId)
                            && channelName.equals(callerChannel);

            if (!validIncoming || !validCaller) {
                return "invalid";
            }

            if ("accepted".equals(callerStatus)
                    && "accepted".equals(incomingStatus)) {
                return "accepted";
            }

            if (!"calling".equals(callerStatus)
                    || !"ringing".equals(incomingStatus)) {
                return "finished";
            }

            transaction.update(incomingRef, "status", "cancelled");
            transaction.update(callerRef, "status", "cancelled");

            return "cancelled";

        }).addOnSuccessListener(result -> {
            cancelInProgress = false;

            if ("accepted".equals(result)) {
                openAcceptedCall();
                return;
            }

            callEnded = true;

            CallManager.getInstance().setInCall(false);
            CallManager.getInstance().resumeListening();

            if ("cancelled".equals(result)) {
                scheduleCallDocumentCleanup();
            }

            finishActivitySafe();

        }).addOnFailureListener(error -> {
            cancelInProgress = false;
            callEnded = true;

            CallManager.getInstance().setInCall(false);
            CallManager.getInstance().resumeListening();

            Toast.makeText(
                    this,
                    "Could not cancel the call",
                    Toast.LENGTH_SHORT
            ).show();

            finishActivitySafe();
        });
    }

    private void scheduleCallDocumentCleanup() {
        if (timeoutHandler == null) {
            return;
        }

        timeoutHandler.postDelayed(() -> {
            db.collection("calls")
                    .document(currentUserId)
                    .delete();

            db.collection("calls")
                    .document(otherUserId)
                    .delete();

        }, CLEANUP_DELAY_MS);
    }

    private void startDialTone() {
        try {
            dialTonePlayer = MediaPlayer.create(this, R.raw.outgoing_call);

            if (dialTonePlayer != null) {
                dialTonePlayer.setLooping(true);
                dialTonePlayer.start();
            }
        } catch (Exception ignored) {
            stopDialTone();
        }
    }

    private void stopDialTone() {
        if (dialTonePlayer == null) {
            return;
        }

        try {
            if (dialTonePlayer.isPlaying()) {
                dialTonePlayer.stop();
            }
        } catch (Exception ignored) {
        }

        try {
            dialTonePlayer.release();
        } catch (Exception ignored) {
        }

        dialTonePlayer = null;
    }

    private void removeTimeout() {
        if (timeoutHandler != null) {
            timeoutHandler.removeCallbacksAndMessages(null);
        }
    }

    private void removeStatusListener() {
        if (statusListener != null) {
            statusListener.remove();
            statusListener = null;
        }
    }

    private void finishActivitySafe() {
        if (!isFinishing() && !isDestroyed()) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        stopDialTone();
        removeTimeout();
        removeStatusListener();

        // Կարևոր է․ այստեղ չենք փոխում CallManager.isInCall-ը։
        // Զանգը կարող է արդեն տեղափոխված լինել CallActivity։

        super.onDestroy();
    }
}
