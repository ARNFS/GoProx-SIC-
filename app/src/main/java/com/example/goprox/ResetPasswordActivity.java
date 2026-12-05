
package com.example.goprox;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.firebase.auth.FirebaseAuth;

public class ResetPasswordActivity extends AppCompatActivity {

    private EditText etResetEmail;
    private Button btnSendReset, btnBackToLogin;
    private ProgressBar pbResetLoading;
    private TextView tvMessage;

    private FirebaseAuth mAuth;
    private boolean busy = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reset_password);

        etResetEmail = findViewById(R.id.etResetEmail);
        btnSendReset = findViewById(R.id.btnSendReset);
        btnBackToLogin = findViewById(R.id.btnBackToLogin);
        pbResetLoading = findViewById(R.id.pbResetLoading);
        tvMessage = findViewById(R.id.tvMessage);

        if (etResetEmail == null
                || btnSendReset == null
                || pbResetLoading == null) {
            Toast.makeText(
                    this,
                    "UI initialization error",
                    Toast.LENGTH_SHORT
            ).show();
            finish();
            return;
        }

        mAuth = FirebaseAuth.getInstance();

        btnSendReset.setOnClickListener(v -> sendResetEmail());

        if (btnBackToLogin != null) {
            btnBackToLogin.setOnClickListener(v -> {
                startActivity(new Intent(this, LoginActivity.class));
                finish();
            });
        }
    }

    private void hideKeyboard() {
        View view = getCurrentFocus();

        if (view == null) return;

        InputMethodManager manager =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);

        if (manager != null) {
            manager.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void sendResetEmail() {
        if (busy) return;

        hideKeyboard();

        etResetEmail.setError(null);

        String email = AuthInputValidator.normalizeEmail(
                etResetEmail.getText().toString()
        );

        if (!AuthInputValidator.isValidEmail(email)) {
            etResetEmail.setError("Enter a valid email address.");
            etResetEmail.requestFocus();
            return;
        }

        setBusy(true);

        if (tvMessage != null) {
            tvMessage.setVisibility(View.GONE);
        }

        mAuth.sendPasswordResetEmail(email)
                .addOnCompleteListener(this, task -> {
                    setBusy(false);

                    // Use the same public response for success and failure
                    // to avoid revealing whether an account exists.
                    showResult(
                            "If an account exists for this email address, "
                                    + "a password reset link will be sent. "
                                    + "Check your inbox and spam folder.",
                            ContextCompat.getColor(
                                    this,
                                    android.R.color.black
                            )
                    );

                    if (task.isSuccessful()) {
                        etResetEmail.setText("");
                    }
                });
    }

    private void setBusy(boolean value) {
        busy = value;

        pbResetLoading.setVisibility(
                value ? View.VISIBLE : View.GONE
        );

        btnSendReset.setEnabled(!value);

        if (btnBackToLogin != null) {
            btnBackToLogin.setEnabled(!value);
        }

        etResetEmail.setEnabled(!value);
    }

    private void showResult(String message, int color) {
        if (tvMessage != null) {
            tvMessage.setVisibility(View.VISIBLE);
            tvMessage.setTextColor(color);
            tvMessage.setText(message);
        } else {
            Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_LONG
            ).show();
        }
    }
}
