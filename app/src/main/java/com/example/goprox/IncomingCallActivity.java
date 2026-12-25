
package com.example.goprox;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

public class IncomingCallActivity extends AppCompatActivity {

    private static final String TAG = "IncomingCallActivity";
    private static final int PERM_REQ = 33;

    private static final String[] PERMISSIONS = {
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.RECORD_AUDIO
    };

    private FirebaseFirestore db;

    private String callId;
    private String callerId;
    private String callerName;
    private String callerPhoto;
    private String channelName;
    private String serviceTitle;
    private String currentUserId;

    private ListenerRegistration statusListener;
    private MediaPlayer ringtonePlayer;

    private boolean callHandled = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        configureLockScreen();

        setContentView(R.layout.activity_incoming_call);

        db = FirebaseFirestore.getInstance();

        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            finish();
            return;
        }

        currentUserId =
                FirebaseAuth.getInstance().getCurrentUser().getUid();

        readIntentData();

        if (!validateIntentData()) {
            Log.w(TAG, "Invalid incoming call intent");
            finish();
            return;
        }

        initializeViews();

        startRingtone();

        listenForCallChanges();
    }

    private void configureLockScreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true);
                setTurnScreenOn(true);
            } else {
                getWindow().addFlags(
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                );
            }
        } catch (Exception e) {
            Log.w(TAG, "Lock screen configuration failed", e);
        }
    }

    private void readIntentData() {
        Intent intent = getIntent();

        if (intent == null) {
            return;
        }

        callId = intent.getStringExtra("callId");
        callerId = intent.getStringExtra("callerId");
        callerName = intent.getStringExtra("callerName");

        callerPhoto = intent.getStringExtra("callerPhotoUrl");

        if (callerPhoto == null) {
            callerPhoto = intent.getStringExtra("callerPhoto");
        }

        channelName = intent.getStringExtra("channelName");
        serviceTitle = intent.getStringExtra("serviceTitle");
    }

    private boolean validateIntentData() {
        return currentUserId != null
                && !currentUserId.isEmpty()
                && callId != null
                && !callId.isEmpty()
                && callerId != null
                && !callerId.isEmpty()
                && channelName != null
                && !channelName.isEmpty()
                && !currentUserId.equals(callerId)
                && channelName.equals(callId);
    }

    private void initializeViews() {
        TextView tvName = findViewById(R.id.tvCallerName);
        TextView tvService = findViewById(R.id.tvServiceTitle);
        ImageView ivPhoto = findViewById(R.id.ivCallerPhoto);

        if (tvName != null) {
            tvName.setText(
                    callerName != null && !callerName.trim().isEmpty()
                            ? callerName
                            : "Unknown"
            );
        }

        if (tvService != null) {
            tvService.setText(
                    serviceTitle != null && !serviceTitle.isEmpty()
                            ? "For: " + serviceTitle
                            : "GoProx Call"
            );
        }

        if (ivPhoto != null) {
            if (callerPhoto != null && !callerPhoto.isEmpty()) {
                Glide.with(this)
                        .load(callerPhoto)
                        .placeholder(R.drawable.ic_profile_placeholder)
                        .error(R.drawable.ic_profile_placeholder)
                        .transform(new CircleCrop())
                        .into(ivPhoto);
            } else {
                ivPhoto.setImageResource(
                        R.drawable.ic_profile_placeholder
                );
            }
        }

        ImageButton btnAccept = findViewById(R.id.btnAccept);
        ImageButton btnDecline = findViewById(R.id.btnDecline);

        if (btnAccept != null) {
            btnAccept.setOnClickListener(v -> {
                if (callHandled) {
                    return;
                }

                if (checkPermissions()) {
                    acceptCall();
                } else {
                    ActivityCompat.requestPermissions(
                            this,
                            PERMISSIONS,
                            PERM_REQ
                    );
                }
            });
        }

        if (btnDecline != null) {
            btnDecline.setOnClickListener(v -> {
                if (!callHandled) {
                    declineCall();
                }
            });
        }
    }

    private void listenForCallChanges() {
        DocumentReference incomingRef =
                db.collection("calls").document(currentUserId);

        statusListener = incomingRef.addSnapshotListener(
                (snapshot, error) -> {

                    if (isFinishing() || isDestroyed() || callHandled) {
                        return;
                    }

                    if (error != null) {
                        Log.e(TAG, "Call listener error", error);
                        return;
                    }

                    if (snapshot == null || !snapshot.exists()) {
                        closeIncomingScreen();
                        return;
                    }

                    if (!matchesIncomingCall(snapshot)) {
                        Log.w(TAG, "Incoming call document mismatch");
                        closeIncomingScreen();
                        return;
                    }

                    String status = snapshot.getString("status");

                    if (!"ringing".equals(status)) {
                        closeIncomingScreen();
                    }
                }
        );
    }

    private boolean matchesIncomingCall(DocumentSnapshot snapshot) {
        return currentUserId.equals(snapshot.getString("calleeId"))
                && callerId.equals(snapshot.getString("callerId"))
                && callId.equals(snapshot.getString("callId"))
                && channelName.equals(snapshot.getString("channelName"));
    }

    private void acceptCall() {
        if (callHandled || !checkPermissions()) {
            return;
        }

        performCallTransition("accepted", true);
    }

    private void declineCall() {
        if (callHandled) {
            return;
        }

        performCallTransition("declined", false);
    }

    private void performCallTransition(
            String targetStatus,
            boolean shouldOpenCall
    ) {
        if (callHandled) {
            return;
        }

        if (currentUserId == null || callerId == null) {
            closeIncomingScreen();
            return;
        }

        callHandled = true;
        stopRingtone();

        DocumentReference incomingRef =
                db.collection("calls").document(currentUserId);

        DocumentReference callerRef =
                db.collection("calls").document(callerId);

        db.runTransaction(transaction -> {

            DocumentSnapshot incomingSnapshot =
                    transaction.get(incomingRef);

            DocumentSnapshot callerSnapshot =
                    transaction.get(callerRef);

            if (!incomingSnapshot.exists()
                    || !callerSnapshot.exists()) {
                throw new IllegalStateException(
                        "Call documents do not exist"
                );
            }

            // Verify the incoming call document.
            if (!currentUserId.equals(
                    incomingSnapshot.getString("calleeId"))
                    || !callerId.equals(
                    incomingSnapshot.getString("callerId"))
                    || !callId.equals(
                    incomingSnapshot.getString("callId"))
                    || !channelName.equals(
                    incomingSnapshot.getString("channelName"))
                    || !"ringing".equals(
                    incomingSnapshot.getString("status"))) {

                throw new IllegalStateException(
                        "Incoming call is no longer valid"
                );
            }

            // Verify the caller state document.
            if (!callerId.equals(
                    callerSnapshot.getString("callerId"))
                    || !currentUserId.equals(
                    callerSnapshot.getString("calleeId"))
                    || !currentUserId.equals(
                    callerSnapshot.getString("otherUserId"))
                    || !callId.equals(
                    callerSnapshot.getString("callId"))
                    || !channelName.equals(
                    callerSnapshot.getString("channelName"))
                    || !"calling".equals(
                    callerSnapshot.getString("status"))) {

                throw new IllegalStateException(
                        "Caller state does not match"
                );
            }

            // Both updates are committed atomically.
            transaction.update(incomingRef, "status", targetStatus);
            transaction.update(callerRef, "status", targetStatus);

            return null;

        }).addOnSuccessListener(unused -> {

            if (isFinishing() || isDestroyed()) {
                return;
            }

            if (shouldOpenCall) {
                openCallActivity();
            } else {
                finish();
            }

        }).addOnFailureListener(error -> {

            Log.e(TAG, "Call transition failed", error);

            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(
                        this,
                        shouldOpenCall
                                ? "Failed to accept call"
                                : "Failed to decline call",
                        Toast.LENGTH_SHORT
                ).show();

                finish();
            }
        });
    }

    private void openCallActivity() {
        if (isFinishing() || isDestroyed()) {
            return;
        }

        Intent intent = new Intent(
                this,
                CallActivity.class
        );

        intent.putExtra("channelName", channelName);
        intent.putExtra("currentUid", currentUserId);
        intent.putExtra("otherUserId", callerId);
        intent.putExtra("remoteUserName", callerName);
        intent.putExtra("serviceTitle", serviceTitle);
        intent.putExtra("isCaller", false);

        try {
            startActivity(intent);
            finish();
        } catch (Exception e) {
            Log.e(TAG, "Failed to open CallActivity", e);
            finish();
        }
    }

    private void closeIncomingScreen() {
        if (callHandled) {
            return;
        }

        callHandled = true;
        stopRingtone();

        if (!isFinishing() && !isDestroyed()) {
            finish();
        }
    }

    private void startRingtone() {
        try {
            ringtonePlayer = new MediaPlayer();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                ringtonePlayer.setAudioAttributes(
                        new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                );
            }

            ringtonePlayer.setDataSource(
                    this,
                    android.net.Uri.parse(
                            "android.resource://"
                                    + getPackageName()
                                    + "/"
                                    + R.raw.incoming_call
                    )
            );

            ringtonePlayer.setLooping(true);
            ringtonePlayer.prepare();
            ringtonePlayer.start();

        } catch (Exception e) {
            Log.w(TAG, "Ringtone playback failed", e);
            stopRingtone();
        }
    }

    private void stopRingtone() {
        if (ringtonePlayer == null) {
            return;
        }

        try {
            if (ringtonePlayer.isPlaying()) {
                ringtonePlayer.stop();
            }
        } catch (Exception e) {
            Log.w(TAG, "Ringtone stop failed", e);
        }

        try {
            ringtonePlayer.release();
        } catch (Exception e) {
            Log.w(TAG, "Ringtone release failed", e);
        }

        ringtonePlayer = null;
    }

    private boolean checkPermissions() {
        for (String permission : PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    permission
            ) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }

        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode != PERM_REQ) {
            return;
        }

        if (grantResults.length == PERMISSIONS.length
                && checkPermissions()) {
            acceptCall();
        } else {
            Toast.makeText(
                    this,
                    "Camera and microphone are required for calls",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    @Override
    protected void onDestroy() {
        stopRingtone();

        if (statusListener != null) {
            statusListener.remove();
            statusListener = null;
        }

        super.onDestroy();
    }
}
