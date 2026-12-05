
package com.example.goprox;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import android.view.View;

import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.functions.FirebaseFunctions;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.hdodenhof.circleimageview.CircleImageView;

public class ProfileActivity extends BaseActivity {

    private CircleImageView ivProfileAvatar;
    private TextView tvName, tvEmail, tvMemberSince, tvNoPosts;
    private Button btnEditProfile, btnLogout, btnMyRequests, btnProviderPlans;
    private RecyclerView rvMyPosts;
    private BottomNavigationView bottomNavigationView;

    private ProfilePostsAdapter postsAdapter;

    private final List<Service> myPostsList = new ArrayList<>();
    private final Set<String> promotedServiceIds = new HashSet<>();

    private FirebaseAuth mAuth;
    private FirebaseUser currentUser;

    private boolean isLoggingOut = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mAuth = FirebaseAuth.getInstance();
        currentUser = mAuth.getCurrentUser();

        if (!hasAuthenticatedSession()) {
            redirectToLogin();
            return;
        }

        setContentView(R.layout.activity_profile);

        if (!initViews()) {
            return;
        }

        setupToolbar();
        loadUserData();
        setupRecyclerView();
        loadUserPosts();
        setupBottomNavigation();
        setupButtons();
    }

    private boolean hasAuthenticatedSession() {
        FirebaseUser user = mAuth != null
                ? mAuth.getCurrentUser()
                : null;

        if (user == null) {
            currentUser = null;
            return false;
        }

        currentUser = user;
        return true;
    }

    private void redirectToLogin() {
        if (isFinishing() || isLoggingOut) {
            return;
        }

        Toast.makeText(
                this,
                "Please sign in",
                Toast.LENGTH_SHORT
        ).show();

        Intent intent = new Intent(
                this,
                LoginActivity.class
        );

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }

    private boolean isActivityUsable() {
        return !isFinishing() && !isDestroyed() && !isLoggingOut;
    }

    private boolean isCurrentUser(String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            return false;
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();

        return user != null && uid.equals(user.getUid());
    }

    private boolean ownsService(Service service) {
        if (service == null || currentUser == null) {
            return false;
        }

        String serviceOwnerId = service.getUserId();

        return serviceOwnerId != null
                && currentUser.getUid().equals(serviceOwnerId);
    }

    private boolean initViews() {
        Toolbar toolbar = findViewById(R.id.toolbar);

        ivProfileAvatar = findViewById(R.id.ivProfileAvatar);
        tvName = findViewById(R.id.tvProfileName);
        tvEmail = findViewById(R.id.tvProfileEmail);
        tvMemberSince = findViewById(R.id.tvMemberSince);
        tvNoPosts = findViewById(R.id.tvNoPosts);

        btnEditProfile = findViewById(R.id.btnEditProfile);
        btnMyRequests = findViewById(R.id.btnMyRequests);
        btnProviderPlans = findViewById(R.id.btnProviderPlans);
        btnLogout = findViewById(R.id.btnLogout);

        rvMyPosts = findViewById(R.id.rvMyPosts);
        bottomNavigationView = findViewById(R.id.bottomNavigation);

        if (btnLogout == null || bottomNavigationView == null) {
            Toast.makeText(
                    this,
                    "UI initialization error",
                    Toast.LENGTH_SHORT
            ).show();

            finish();
            return false;
        }

        if (toolbar != null) {
            setSupportActionBar(toolbar);
        }

        return true;
    }

    private void setupToolbar() {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle("Profile");
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
    }

    private void loadUserData() {
        if (!hasAuthenticatedSession()) {
            redirectToLogin();
            return;
        }

        String name = currentUser.getDisplayName();
        String email = currentUser.getEmail();

        long creationTime = 0;

        try {
            if (currentUser.getMetadata() != null) {
                creationTime = currentUser.getMetadata()
                        .getCreationTimestamp();
            }
        } catch (Exception ignored) {
        }

        if (tvName != null) {
            tvName.setText(
                    name != null && !name.trim().isEmpty()
                            ? name
                            : "User"
            );
        }

        if (tvEmail != null) {
            tvEmail.setText(
                    email != null && !email.trim().isEmpty()
                            ? email
                            : "No email"
            );
        }

        if (tvMemberSince != null) {
            if (creationTime > 0) {
                SimpleDateFormat sdf = new SimpleDateFormat(
                        "MMM yyyy",
                        Locale.getDefault()
                );

                String date = sdf.format(new Date(creationTime));
                tvMemberSince.setText("Member since " + date);
            } else {
                tvMemberSince.setText("Member");
            }
        }

        if (ivProfileAvatar != null) {
            if (currentUser.getPhotoUrl() != null) {
                Glide.with(this)
                        .load(currentUser.getPhotoUrl())
                        .placeholder(R.drawable.ic_profile_placeholder)
                        .error(R.drawable.ic_profile_placeholder)
                        .into(ivProfileAvatar);
            } else {
                ivProfileAvatar.setImageResource(
                        R.drawable.ic_profile_placeholder
                );
            }
        }
    }

    private void loadUserPosts() {
        if (!hasAuthenticatedSession()) {
            redirectToLogin();
            return;
        }

        final String requestedUid = currentUser.getUid();

        myPostsList.clear();
        updatePostsView();

        FirebaseService firebaseService = new FirebaseService();

        firebaseService.getAllServices(services -> {
            runOnUiThread(() -> {
                if (!isActivityUsable()) {
                    return;
                }

                if (!isCurrentUser(requestedUid)) {
                    redirectToLogin();
                    return;
                }

                myPostsList.clear();

                if (services != null) {
                    for (Service service : services) {
                        if (service != null
                                && requestedUid.equals(service.getUserId())) {
                            myPostsList.add(service);
                        }
                    }
                }

                updatePostsView();
            });
        });
    }

    private void updatePostsView() {
        if (!isActivityUsable()) {
            return;
        }

        if (myPostsList.isEmpty()) {
            if (tvNoPosts != null) {
                tvNoPosts.setVisibility(View.VISIBLE);
            }

            if (rvMyPosts != null) {
                rvMyPosts.setVisibility(View.GONE);
            }
        } else {
            if (tvNoPosts != null) {
                tvNoPosts.setVisibility(View.GONE);
            }

            if (rvMyPosts != null) {
                rvMyPosts.setVisibility(View.VISIBLE);
            }
        }

        if (postsAdapter != null) {
            postsAdapter.notifyDataSetChanged();
        }
    }

    private void setupRecyclerView() {
        if (rvMyPosts == null) {
            return;
        }

        rvMyPosts.setLayoutManager(
                new LinearLayoutManager(this)
        );

        postsAdapter = new ProfilePostsAdapter(myPostsList);
        rvMyPosts.setAdapter(postsAdapter);

        postsAdapter.setOnItemClickListener(position -> {
            if (!isActivityUsable() || !hasAuthenticatedSession()) {
                redirectToLogin();
                return;
            }

            if (position < 0 || position >= myPostsList.size()) {
                return;
            }

            Service service = myPostsList.get(position);

            if (ownsService(service)) {
                openEditService(service);
            }
        });

        postsAdapter.setOnItemLongClickListener(position -> {
            if (!isActivityUsable() || !hasAuthenticatedSession()) {
                redirectToLogin();
                return;
            }

            if (position < 0 || position >= myPostsList.size()) {
                return;
            }

            Service service = myPostsList.get(position);

            if (ownsService(service)) {
                showDeleteConfirmation(service, position);
            }
        });

        postsAdapter.setOnPromotionClickListener((service, isPromoted) -> {
            if (!isActivityUsable() || !hasAuthenticatedSession()) {
                redirectToLogin();
                return;
            }

            if (!ownsService(service)
                    || service.getId() == null
                    || service.getId().trim().isEmpty()) {
                return;
            }

            if (isPromoted) {
                removePromotion(service.getId());
            } else {
                Intent intent = new Intent(
                        this,
                        ProviderPlansActivity.class
                );

                intent.putExtra("serviceId", service.getId());
                startActivity(intent);
            }
        });
    }

    private void openEditService(Service service) {
        if (!isActivityUsable()
                || !hasAuthenticatedSession()
                || !ownsService(service)) {
            return;
        }

        Intent intent = new Intent(
                this,
                AddPostActivity.class
        );

        intent.putExtra("serviceId", service.getId());
        intent.putExtra("name", service.getName());
        intent.putExtra("profession", service.getProfession());
        intent.putExtra("description", service.getDescription());
        intent.putExtra("price", service.getPrice());
        intent.putExtra("country", service.getCountry());
        intent.putExtra("city", service.getCity());
        intent.putExtra("imageUrl", service.getImageUrl());

        startActivity(intent);
    }

    private void showDeleteConfirmation(
            Service service,
            int position
    ) {
        if (!isActivityUsable()
                || !hasAuthenticatedSession()
                || !ownsService(service)
                || service.getId() == null
                || service.getId().trim().isEmpty()) {
            return;
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Delete Service")
                .setMessage(
                        "Are you sure you want to delete \""
                                + service.getName()
                                + "\"?"
                )
                .setIcon(R.drawable.ic_warning)
                .setPositiveButton(
                        "Delete",
                        (d, which) -> {
                            if (!isActivityUsable()
                                    || !hasAuthenticatedSession()
                                    || !ownsService(service)) {
                                redirectToLogin();
                                return;
                            }

                            String serviceId = service.getId();

                            if (serviceId == null
                                    || serviceId.trim().isEmpty()) {
                                return;
                            }

                            String requestedUid = currentUser.getUid();

                            FirebaseFirestore.getInstance()
                                    .collection("services")
                                    .document(serviceId)
                                    .delete()
                                    .addOnSuccessListener(aVoid -> {
                                        if (!isActivityUsable()
                                                || !isCurrentUser(requestedUid)) {
                                            return;
                                        }

                                        int currentPosition =
                                                myPostsList.indexOf(service);

                                        if (currentPosition >= 0) {
                                            myPostsList.remove(currentPosition);

                                            if (postsAdapter != null) {
                                                postsAdapter.notifyItemRemoved(
                                                        currentPosition
                                                );
                                            }
                                        }

                                        updatePostsView();

                                        Toast.makeText(
                                                this,
                                                "Deleted!",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    })
                                    .addOnFailureListener(error -> {
                                        if (!isActivityUsable()) {
                                            return;
                                        }

                                        Toast.makeText(
                                                this,
                                                "Delete failed",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    });
                        }
                )
                .setNegativeButton("Cancel", null)
                .create();

        dialog.show();

        try {
            int yellowColor = ContextCompat.getColor(
                    this,
                    android.R.color.holo_orange_dark
            );

            dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
            ).setTextColor(yellowColor);

        } catch (Exception ignored) {
        }
    }

    private void setupBottomNavigation() {
        if (bottomNavigationView == null) {
            return;
        }

        bottomNavigationView.setOnNavigationItemSelectedListener(item -> {
            if (!hasAuthenticatedSession()) {
                redirectToLogin();
                return false;
            }

            int id = item.getItemId();

            if (id == R.id.nav_home) {
                startActivity(
                        new Intent(this, HomeActivity.class)
                );

                finish();
                return true;

            } else if (id == R.id.nav_chats) {
                startActivity(
                        new Intent(this, ChatListActivity.class)
                );

                finish();
                return true;

            } else if (id == R.id.nav_add) {
                startActivity(
                        new Intent(this, AddPostActivity.class)
                );

                finish();
                return true;

            } else if (id == R.id.nav_profile) {
                return true;
            }

            return false;
        });

        bottomNavigationView.setSelectedItemId(
                R.id.nav_profile
        );
    }

    private void setupButtons() {
        if (btnProviderPlans != null) {
            btnProviderPlans.setOnClickListener(v -> {
                if (!hasAuthenticatedSession()) {
                    redirectToLogin();
                    return;
                }

                startActivity(
                        new Intent(this, ProviderPlansActivity.class)
                );
            });
        }

        if (btnEditProfile != null) {
            btnEditProfile.setOnClickListener(v -> {
                if (!hasAuthenticatedSession()) {
                    redirectToLogin();
                    return;
                }

                startActivity(
                        new Intent(this, EditProfileActivity.class)
                );
            });
        }

        if (btnMyRequests != null) {
            btnMyRequests.setOnClickListener(v -> {
                if (!hasAuthenticatedSession()) {
                    redirectToLogin();
                    return;
                }

                startActivity(
                        new Intent(this, ServiceRequestsActivity.class)
                );
            });
        }

        if (btnLogout != null) {
            btnLogout.setOnClickListener(v -> showLogoutDialog());
        }
    }

    private void loadActivePromotions() {
        if (!isActivityUsable() || !hasAuthenticatedSession()) {
            return;
        }

        final String requestedUid = currentUser.getUid();

        if (postsAdapter != null) {
            postsAdapter.setPromotionStateUnknown();
        }

        FirebaseFirestore.getInstance()
                .collection("servicePromotions")
                .whereEqualTo("ownerUid", requestedUid)
                .whereGreaterThan("expiresAt", Timestamp.now())
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isActivityUsable()
                            || !isCurrentUser(requestedUid)) {
                        return;
                    }

                    promotedServiceIds.clear();

                    for (com.google.firebase.firestore.DocumentSnapshot document
                            : snapshot.getDocuments()) {
                        promotedServiceIds.add(document.getId());
                    }

                    if (postsAdapter != null) {
                        postsAdapter.setPromotedServiceIds(
                                new HashSet<>(promotedServiceIds)
                        );
                    }
                })
                .addOnFailureListener(error -> {
                    if (!isActivityUsable()
                            || !isCurrentUser(requestedUid)) {
                        return;
                    }

                    if (postsAdapter != null) {
                        postsAdapter.setPromotionStateUnavailable();
                    }
                });
    }

    private void removePromotion(String serviceId) {
        if (!isActivityUsable()
                || !hasAuthenticatedSession()
                || serviceId == null
                || serviceId.trim().isEmpty()) {
            return;
        }

        final String requestedUid = currentUser.getUid();

        java.util.Map<String, Object> payload =
                new java.util.HashMap<>();

        payload.put("serviceId", serviceId);

        FirebaseFunctions.getInstance("europe-west1")
                .getHttpsCallable("removeProviderPromotion")
                .call(payload)
                .addOnSuccessListener(result -> {
                    if (!isActivityUsable()
                            || !isCurrentUser(requestedUid)) {
                        return;
                    }

                    GoProxAnalytics.logPromotionRemoved(this);

                    Toast.makeText(
                            this,
                            "Promotion stopped. The listing can still appear in regular search.",
                            Toast.LENGTH_LONG
                    ).show();

                    loadActivePromotions();
                })
                .addOnFailureListener(error -> {
                    if (!isActivityUsable()
                            || !isCurrentUser(requestedUid)) {
                        return;
                    }

                    Toast.makeText(
                            this,
                            "Couldn't stop the promotion. Try again.",
                            Toast.LENGTH_LONG
                    ).show();
                });
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (mAuth == null) {
            mAuth = FirebaseAuth.getInstance();
        }

        if (!hasAuthenticatedSession()) {
            redirectToLogin();
            return;
        }

        loadActivePromotions();
    }

    private void showLogoutDialog() {
        if (!isActivityUsable() || !hasAuthenticatedSession()) {
            redirectToLogin();
            return;
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Logout")
                .setMessage("Are you sure you want to logout?")
                .setPositiveButton(
                        "Yes",
                        (d, which) -> performLogout()
                )
                .setNegativeButton(
                        "No",
                        (d, which) -> d.dismiss()
                )
                .setIcon(R.drawable.ic_warning)
                .create();

        dialog.show();

        try {
            dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
            ).setTextColor(
                    ContextCompat.getColor(
                            this,
                            android.R.color.holo_orange_dark
                    )
            );
        } catch (Exception ignored) {
        }
    }

    private void performLogout() {
        if (isLoggingOut) {
            return;
        }

        isLoggingOut = true;

        if (mAuth == null) {
            mAuth = FirebaseAuth.getInstance();
        }

        mAuth.signOut();

        currentUser = null;
        myPostsList.clear();
        promotedServiceIds.clear();

        Intent intent = new Intent(
                this,
                LoginActivity.class
        );

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }
}
