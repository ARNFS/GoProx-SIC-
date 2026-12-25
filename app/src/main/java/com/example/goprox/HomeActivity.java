
package com.example.goprox;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class HomeActivity extends BaseActivity implements OnMapReadyCallback {

    private static final String TAG = "HomeActivity";
    private static final int NOTIFICATION_PERMISSION_REQUEST_CODE = 1001;

    private RecyclerView recyclerView;
    private ServiceAdapter serviceAdapter;
    private BottomNavigationView bottomNavigationView;
    private TextView tvWelcome;
    private EditText etSearch;
    private ImageView ivAIToggle, ivFilter;
    private LinearLayout llNotFound;
    private TextView tvEmptyTitle, tvEmptyMessage;
    private ImageView ivEmptyState;
    private Button btnEmptyAction;
    private ProgressBar pbServicesLoading;

    private final List<Service> serviceList = new ArrayList<>();
    private final List<Service> originalServiceList = new ArrayList<>();

    private FirebaseService firebaseService;
    private ArrayList<String> aiFilterList;

    private GoogleMap mMap;
    private FusedLocationProviderClient fusedLocationClient;

    private final Map<String, Service> markerServiceMap = new HashMap<>();
    private final Set<String> sponsoredServiceIds = new HashSet<>();

    private Set<String> selectedProfessions = new HashSet<>();

    private int minPrice = -1;
    private int maxPrice = -1;

    private float minRating = 0;

    private String filterCity = "";
    private String filterCountry = "";

    private int sortBy = 0;

    private boolean isFiltered = false;
    private boolean isLoadingServices;
    private boolean serviceLoadFailed;

    private List<String> cityList = new ArrayList<>();
    private List<String> countryList = new ArrayList<>();

    // UID of the user who opened this HomeActivity instance.
    private String authenticatedUid;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!requireAuthenticatedSession()) {
            return;
        }

        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();

        if (currentUser == null || currentUser.isAnonymous()) {
            requireAuthenticatedSession();
            return;
        }

        authenticatedUid = currentUser.getUid();

        setContentView(R.layout.activity_home);

        aiFilterList = getIntent().getStringArrayListExtra(
                "profession_filter_list"
        );

        loadCityCountryLists();

        initViews();

        if (isFinishing() || isDestroyed()) {
            return;
        }

        setWelcomeMessage();
        setupRecyclerView();
        setupMap();

        firebaseService = new FirebaseService();

        loadServicesFromFirebase();

        setupAIToggle();
        setupFilterButton();
        setupSearch();
        setupBottomNavigation();
        setupItemClickListener();
        setupLongClickListener();

        GoProxAnalytics.logHomeOpened(this);

        requestNotificationPermission();
    }

    /**
     * Checks that this Activity still belongs to the same authenticated user.
     *
     * If the session has disappeared, BaseActivity redirects to LoginActivity.
     * If another user has signed in, this Activity is closed and the app
     * returns to its authentication router.
     */
    private boolean isSessionValid() {
        if (isFinishing() || isDestroyed()) {
            return false;
        }

        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();

        if (currentUser == null || currentUser.isAnonymous()) {
            requireAuthenticatedSession();
            return false;
        }

        if (authenticatedUid == null) {
            authenticatedUid = currentUser.getUid();
            return true;
        }

        if (!authenticatedUid.equals(currentUser.getUid())) {
            android.util.Log.w(
                    TAG,
                    "Authenticated user changed. Closing stale HomeActivity."
            );

            Intent intent = new Intent(this, MainActivity.class);
            intent.setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK
            );

            startActivity(intent);
            finish();

            return false;
        }

        return true;
    }

    /**
     * Checks both the current session and the UID captured when an
     * asynchronous operation was started.
     */
    private boolean isSessionValidFor(String expectedUid) {
        if (expectedUid == null || !isSessionValid()) {
            return false;
        }

        return expectedUid.equals(authenticatedUid);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }

        if (!isSessionValid()) {
            return;
        }

        if (ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED) {
            return;
        }

        requestPermissions(
                new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS
                },
                NOTIFICATION_PERMISSION_REQUEST_CODE
        );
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

        if (requestCode != NOTIFICATION_PERMISSION_REQUEST_CODE) {
            return;
        }

        if (!isSessionValid()) {
            return;
        }

        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {

            Toast.makeText(
                    this,
                    "Notifications enabled.",
                    Toast.LENGTH_SHORT
            ).show();

        } else {
            Toast.makeText(
                    this,
                    "Notifications are disabled. You may miss incoming calls.",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!isSessionValid()) {
            return;
        }

        loadActivePromotions();
    }

    private void loadActivePromotions() {
        if (!isSessionValid()) {
            return;
        }

        final String requestUid = authenticatedUid;

        FirebaseFirestore.getInstance()
                .collection("servicePromotions")
                .whereGreaterThan("expiresAt", Timestamp.now())
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isSessionValidFor(requestUid)) {
                        return;
                    }

                    synchronized (sponsoredServiceIds) {
                        sponsoredServiceIds.clear();

                        for (com.google.firebase.firestore.DocumentSnapshot document
                                : snapshot.getDocuments()) {
                            sponsoredServiceIds.add(document.getId());
                        }
                    }

                    if (serviceAdapter != null) {
                        serviceAdapter.setSponsoredServiceIds(
                                new HashSet<>(sponsoredServiceIds)
                        );

                        synchronized (serviceList) {
                            applySorting(serviceList);
                            serviceAdapter.updateList(
                                    new ArrayList<>(serviceList)
                            );
                        }

                        addMarkersToMap();
                    }
                })
                .addOnFailureListener(error -> {
                    if (!isSessionValidFor(requestUid)) {
                        return;
                    }

                    android.util.Log.w(
                            TAG,
                            "Failed to load active promotions.",
                            error
                    );

                    synchronized (sponsoredServiceIds) {
                        sponsoredServiceIds.clear();
                    }

                    if (serviceAdapter != null) {
                        serviceAdapter.setSponsoredServiceIds(
                                new HashSet<>()
                        );
                    }
                });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        if (!isSessionValid() || intent == null) {
            return;
        }

        setIntent(intent);

        aiFilterList = intent.getStringArrayListExtra(
                "profession_filter_list"
        );

        if (firebaseService != null) {
            loadServicesFromFirebase();
        }
    }

    private void loadCityCountryLists() {
        cityList = readRawFile(R.raw.cities);
        countryList = readRawFile(R.raw.countries);
    }

    private List<String> readRawFile(int resId) {
        List<String> list = new ArrayList<>();

        try (InputStream inputStream =
                     getResources().openRawResource(resId);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(inputStream)
             )) {

            String line;

            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    list.add(line.trim());
                }
            }

        } catch (Exception error) {
            android.util.Log.e(
                    TAG,
                    "Failed to read raw resource: " + resId,
                    error
            );
        }

        return list;
    }

    private void initViews() {
        recyclerView = findViewById(R.id.recyclerView);
        bottomNavigationView = findViewById(R.id.bottomNavigation);
        tvWelcome = findViewById(R.id.tvWelcome);
        etSearch = findViewById(R.id.etSearch);
        ivAIToggle = findViewById(R.id.ivAIToggle);
        ivFilter = findViewById(R.id.ivFilter);
        llNotFound = findViewById(R.id.llNotFound);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptyMessage = findViewById(R.id.tvEmptyMessage);
        ivEmptyState = findViewById(R.id.ivEmptyState);
        btnEmptyAction = findViewById(R.id.btnEmptyAction);
        pbServicesLoading = findViewById(R.id.pbServicesLoading);

        if (recyclerView == null || bottomNavigationView == null) {
            Toast.makeText(
                    this,
                    "UI initialization error",
                    Toast.LENGTH_SHORT
            ).show();

            finish();
        }
    }

    private void setupMap() {
        if (!isSessionValid()) {
            return;
        }

        SupportMapFragment mapFragment =
                (SupportMapFragment) getSupportFragmentManager()
                        .findFragmentById(R.id.mapView);

        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        try {
            fusedLocationClient =
                    LocationServices.getFusedLocationProviderClient(this);
        } catch (Exception error) {
            fusedLocationClient = null;
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        if (!isSessionValid()) {
            return;
        }

        mMap = googleMap;

        if (mMap == null) {
            return;
        }

        try {
            if (checkSelfPermission(
                    android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED) {

                mMap.setMyLocationEnabled(true);
            }

        } catch (SecurityException error) {
            android.util.Log.w(
                    TAG,
                    "Location permission unavailable.",
                    error
            );
        }

        if (fusedLocationClient != null) {
            try {
                boolean hasLocationPermission =
                        checkSelfPermission(
                                android.Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                                || checkSelfPermission(
                                android.Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED;

                if (hasLocationPermission) {
                    final String requestUid = authenticatedUid;

                    fusedLocationClient.getLastLocation()
                            .addOnSuccessListener(location -> {
                                if (location != null
                                        && mMap != null
                                        && isSessionValidFor(requestUid)) {

                                    LatLng currentLatLng = new LatLng(
                                            location.getLatitude(),
                                            location.getLongitude()
                                    );

                                    mMap.moveCamera(
                                            CameraUpdateFactory.newLatLngZoom(
                                                    currentLatLng,
                                                    12
                                            )
                                    );
                                }
                            })
                            .addOnFailureListener(error ->
                                    android.util.Log.w(
                                            TAG,
                                            "Could not retrieve last location.",
                                            error
                                    )
                            );
                }

            } catch (SecurityException error) {
                android.util.Log.w(
                        TAG,
                        "Location access was denied.",
                        error
                );
            }
        }

        addMarkersToMap();
    }

    private void addMarkersToMap() {
        if (!isSessionValid() || mMap == null) {
            return;
        }

        mMap.clear();
        markerServiceMap.clear();

        synchronized (serviceList) {
            for (Service service : serviceList) {
                if (service == null) {
                    continue;
                }

                try {
                    double lat = service.getLatitude();
                    double lng = service.getLongitude();

                    if (!Double.isFinite(lat)
                            || !Double.isFinite(lng)
                            || lat < -90
                            || lat > 90
                            || lng < -180
                            || lng > 180
                            || (lat == 0.0 && lng == 0.0)) {
                        continue;
                    }

                    LatLng position = new LatLng(lat, lng);

                    Marker marker = mMap.addMarker(
                            new MarkerOptions()
                                    .position(position)
                                    .title(service.getName())
                                    .snippet(service.getProfession())
                                    .icon(BitmapDescriptorFactory.defaultMarker(
                                            BitmapDescriptorFactory.HUE_RED
                                    ))
                    );

                    if (marker != null) {
                        markerServiceMap.put(
                                marker.getId(),
                                service
                        );
                    }

                } catch (Exception error) {
                    android.util.Log.w(
                            TAG,
                            "Could not create service marker.",
                            error
                    );
                }
            }
        }

        mMap.setOnMarkerClickListener(marker -> {
            if (!isSessionValid() || marker == null) {
                return false;
            }

            Service service = markerServiceMap.get(marker.getId());

            if (service != null) {
                openServiceDetail(service);
                return true;
            }

            return false;
        });
    }

    private void openServiceDetail(Service service) {
        if (!isSessionValid() || service == null) {
            return;
        }

        GoProxAnalytics.logServiceDetailOpened(this);

        Intent intent = new Intent(
                this,
                ServiceDetailActivity.class
        );

        intent.putExtra("serviceId", service.getId());
        intent.putExtra("name", service.getName());
        intent.putExtra("profession", service.getProfession());
        intent.putExtra("description", service.getDescription());
        intent.putExtra("price", service.getPrice());
        intent.putExtra("priceType", service.getPriceType());
        intent.putExtra("rating", service.getRating());
        intent.putExtra("ratingCount", service.getRatingCount());
        intent.putExtra("ratingVerified", service.isRatingVerified());
        intent.putExtra("imageUrl", service.getImageUrl());
        intent.putExtra("userId", service.getUserId());
        intent.putExtra("country", service.getCountry());
        intent.putExtra("city", service.getCity());

        startActivity(intent);
    }

    private void setWelcomeMessage() {
        if (tvWelcome == null || !isSessionValid()) {
            return;
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();

        String userName = user != null
                && user.getDisplayName() != null
                && !user.getDisplayName().trim().isEmpty()
                ? user.getDisplayName()
                : "User";

        tvWelcome.setText("Welcome, " + userName + "!");
    }

    private void setupRecyclerView() {
        if (recyclerView == null) {
            return;
        }

        recyclerView.setLayoutManager(
                new LinearLayoutManager(this)
        );

        serviceAdapter = new ServiceAdapter(serviceList);
        recyclerView.setAdapter(serviceAdapter);
    }

    private void loadServicesFromFirebase() {
        if (!isSessionValid() || firebaseService == null) {
            return;
        }

        final String requestUid = authenticatedUid;

        isLoadingServices = true;
        serviceLoadFailed = false;

        updateEmptyView();

        firebaseService.getAllServicesWithResult(
                new FirebaseService.ServiceResultCallback() {

                    @Override
                    public void onSuccess(List<Service> services) {
                        runOnUiThread(() -> {
                            if (!isSessionValidFor(requestUid)) {
                                return;
                            }

                            isLoadingServices = false;
                            serviceLoadFailed = false;

                            synchronized (originalServiceList) {
                                originalServiceList.clear();

                                if (services != null) {
                                    originalServiceList.addAll(services);
                                }
                            }

                            refreshDisplayedServices();
                        });
                    }

                    @Override
                    public void onFailure(Exception error) {
                        runOnUiThread(() -> {
                            if (!isSessionValidFor(requestUid)) {
                                return;
                            }

                            isLoadingServices = false;
                            serviceLoadFailed = true;

                            android.util.Log.e(
                                    TAG,
                                    "Failed to load services.",
                                    error
                            );

                            updateEmptyView();
                        });
                    }
                }
        );
    }

    private void refreshDisplayedServices() {
        if (!isSessionValid()) {
            return;
        }

        List<Service> filtered = getBaseFilteredServices();

        String query = etSearch != null
                ? etSearch.getText().toString().trim()
                : "";

        if (!query.isEmpty()) {
            filtered = ServiceSearchFilter.filter(filtered, query);
        }

        applySorting(filtered);

        synchronized (serviceList) {
            serviceList.clear();
            serviceList.addAll(filtered);
        }

        if (serviceAdapter != null) {
            serviceAdapter.updateList(
                    new ArrayList<>(filtered)
            );
        }

        updateEmptyView();
        addMarkersToMap();
    }

    private List<Service> getBaseFilteredServices() {
        List<Service> source;

        synchronized (originalServiceList) {
            source = new ArrayList<>(originalServiceList);
        }

        if (aiFilterList != null && !aiFilterList.isEmpty()) {
            List<Service> filtered = new ArrayList<>();

            for (Service service : source) {
                if (service == null) {
                    continue;
                }

                String profession = service.getProfession() != null
                        ? service.getProfession().toLowerCase()
                        : "";

                String description = service.getDescription() != null
                        ? service.getDescription().toLowerCase()
                        : "";

                StringBuilder allText = new StringBuilder(
                        profession + " " + description
                );

                if (service.getTags() != null) {
                    for (String tag : service.getTags()) {
                        if (tag != null) {
                            allText.append(" ")
                                    .append(tag.toLowerCase());
                        }
                    }
                }

                for (String filterTerm : aiFilterList) {
                    if (filterTerm == null) {
                        continue;
                    }

                    String term = filterTerm.trim().toLowerCase();

                    if (!term.isEmpty()
                            && allText.toString().contains(term)) {
                        filtered.add(service);
                        break;
                    }
                }
            }

            source = filtered;
        }

        if (isFiltered) {
            List<Service> filtered = new ArrayList<>();

            for (Service service : source) {
                if (service == null) {
                    continue;
                }

                if (!selectedProfessions.isEmpty()) {
                    String profession = service.getProfession() != null
                            ? service.getProfession()
                            : "";

                    if (!selectedProfessions.contains(profession)) {
                        continue;
                    }
                }

                double price = extractPrice(service);

                if (minPrice >= 0 && price < minPrice) {
                    continue;
                }

                if (maxPrice >= 0 && price > maxPrice) {
                    continue;
                }

                if (minRating > 0
                        && service.getRating() < minRating) {
                    continue;
                }

                if (!filterCity.isEmpty()) {
                    String city = service.getCity() != null
                            ? service.getCity().toLowerCase()
                            : "";

                    if (!city.contains(filterCity.toLowerCase())) {
                        continue;
                    }
                }

                if (!filterCountry.isEmpty()) {
                    String country = service.getCountry() != null
                            ? service.getCountry().toLowerCase()
                            : "";

                    if (!country.contains(filterCountry.toLowerCase())) {
                        continue;
                    }
                }

                filtered.add(service);
            }

            source = filtered;
        }

        return source;
    }

    private void applyAiFilter() {
        refreshDisplayedServices();
    }

    private void applyManualFilter() {
        refreshDisplayedServices();
    }

    private void applySorting(List<Service> list) {
        if (list == null) {
            return;
        }

        switch (sortBy) {
            case 0:
                Collections.sort(
                        list,
                        this::compareDefaultMarketplaceOrder
                );
                break;

            case 1:
                Collections.sort(
                        list,
                        (a, b) -> Float.compare(
                                b != null ? b.getRating() : 0,
                                a != null ? a.getRating() : 0
                        )
                );
                break;

            case 2:
                Collections.sort(
                        list,
                        (a, b) -> Float.compare(
                                a != null ? a.getRating() : 0,
                                b != null ? b.getRating() : 0
                        )
                );
                break;

            case 3:
                list.sort((a, b) ->
                        Double.compare(
                                extractPrice(a),
                                extractPrice(b)
                        )
                );
                break;

            case 4:
                list.sort((a, b) ->
                        Double.compare(
                                extractPrice(b),
                                extractPrice(a)
                        )
                );
                break;

            case 5:
                list.sort((a, b) ->
                        safeString(a != null ? a.getName() : "")
                                .compareToIgnoreCase(
                                        safeString(
                                                b != null ? b.getName() : ""
                                        )
                                )
                );
                break;

            case 6:
                list.sort((a, b) ->
                        safeString(b != null ? b.getName() : "")
                                .compareToIgnoreCase(
                                        safeString(
                                                a != null ? a.getName() : ""
                                        )
                                )
                );
                break;
        }
    }

    private int compareDefaultMarketplaceOrder(
            Service left,
            Service right
    ) {
        boolean leftSponsored;
        boolean rightSponsored;

        synchronized (sponsoredServiceIds) {
            leftSponsored = left != null
                    && left.getId() != null
                    && sponsoredServiceIds.contains(left.getId());

            rightSponsored = right != null
                    && right.getId() != null
                    && sponsoredServiceIds.contains(right.getId());
        }

        if (leftSponsored != rightSponsored) {
            return leftSponsored ? -1 : 1;
        }

        return Float.compare(
                right != null ? right.getRating() : 0,
                left != null ? left.getRating() : 0
        );
    }

    private double extractPrice(Service service) {
        if (service == null || service.getPrice() == null) {
            return 0.0;
        }

        String normalized = service.getPrice()
                .trim()
                .replace(",", ".")
                .replaceAll("[^0-9.\\-]", "");

        if (normalized.isEmpty()) {
            return 0.0;
        }

        try {
            double price = Double.parseDouble(normalized);

            if (!Double.isFinite(price)) {
                return 0.0;
            }

            return Math.max(0.0, price);

        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private String safeString(String value) {
        return value == null ? "" : value;
    }

    private void updateEmptyView() {
        if (recyclerView == null || llNotFound == null) {
            return;
        }

        if (pbServicesLoading != null) {
            pbServicesLoading.setVisibility(
                    isLoadingServices ? View.VISIBLE : View.GONE
            );
        }

        if (isLoadingServices) {
            recyclerView.setVisibility(View.GONE);
            llNotFound.setVisibility(View.VISIBLE);

            if (tvEmptyTitle != null) {
                tvEmptyTitle.setVisibility(View.GONE);
            }

            if (tvEmptyMessage != null) {
                tvEmptyMessage.setVisibility(View.GONE);
            }

            if (ivEmptyState != null) {
                ivEmptyState.setVisibility(View.GONE);
            }

            if (btnEmptyAction != null) {
                btnEmptyAction.setVisibility(View.GONE);
            }

            return;
        }

        if (serviceList.isEmpty()) {
            recyclerView.setVisibility(View.GONE);
            llNotFound.setVisibility(View.VISIBLE);

            if (ivEmptyState != null) {
                ivEmptyState.setVisibility(View.VISIBLE);
            }

            boolean hasFilters =
                    (etSearch != null
                            && !etSearch.getText().toString().trim().isEmpty())
                            || isFiltered
                            || (aiFilterList != null
                            && !aiFilterList.isEmpty());

            boolean noListings =
                    originalServiceList.isEmpty()
                            && !serviceLoadFailed
                            && !hasFilters;

            if (tvEmptyTitle != null) {
                tvEmptyTitle.setVisibility(View.VISIBLE);

                tvEmptyTitle.setText(
                        serviceLoadFailed
                                ? "Couldn't load services"
                                : noListings
                                  ? "Your next great find starts here"
                                  : "No matching services yet"
                );
            }

            if (tvEmptyMessage != null) {
                tvEmptyMessage.setVisibility(View.VISIBLE);

                tvEmptyMessage.setText(
                        serviceLoadFailed
                                ? "Check your connection and try again."
                                : noListings
                                  ? "No providers have listed a service here yet. You can be the first to offer one."
                                  : "Try a different search or clear your filters to see more providers."
                );
            }

            if (btnEmptyAction != null) {
                btnEmptyAction.setVisibility(View.VISIBLE);

                btnEmptyAction.setText(
                        serviceLoadFailed
                                ? "Try again"
                                : noListings
                                  ? "Offer a service"
                                  : "Clear search and filters"
                );

                btnEmptyAction.setOnClickListener(v -> {
                    if (!isSessionValid()) {
                        return;
                    }

                    if (serviceLoadFailed) {
                        loadServicesFromFirebase();

                    } else if (noListings) {
                        startActivity(
                                new Intent(this, AddPostActivity.class)
                        );

                    } else if (hasFilters) {
                        clearSearchAndFilters();
                    }
                });
            }

        } else {
            recyclerView.setVisibility(View.VISIBLE);
            llNotFound.setVisibility(View.GONE);
        }
    }

    private void clearSearchAndFilters() {
        if (!isSessionValid()) {
            return;
        }

        if (etSearch != null) {
            etSearch.setText("");
        }

        aiFilterList = null;

        selectedProfessions.clear();

        minPrice = -1;
        maxPrice = -1;

        minRating = 0;

        filterCity = "";
        filterCountry = "";

        sortBy = 0;
        isFiltered = false;

        refreshDisplayedServices();
    }

    private void setupAIToggle() {
        if (ivAIToggle != null) {
            ivAIToggle.setOnClickListener(v -> {
                if (!isSessionValid()) {
                    return;
                }

                startActivity(
                        new Intent(this, AIDialogActivity.class)
                );
            });
        }
    }

    private void setupFilterButton() {
        if (ivFilter != null) {
            ivFilter.setOnClickListener(v -> {
                if (!isSessionValid()) {
                    return;
                }

                showFilterDialog();
            });
        }
    }

    private void showFilterDialog() {
        if (!isSessionValid()) {
            return;
        }

        AlertDialog.Builder builder =
                new AlertDialog.Builder(this);

        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_filter, null);

        builder.setView(view);

        LinearLayout llProfessions =
                view.findViewById(R.id.llProfessions);

        EditText etMinPrice =
                view.findViewById(R.id.etMinPrice);

        EditText etMaxPrice =
                view.findViewById(R.id.etMaxPrice);

        RatingBar ratingBarFilter =
                view.findViewById(R.id.ratingBarFilter);

        Spinner spinnerSortBy =
                view.findViewById(R.id.spinnerSortBy);

        AutoCompleteTextView etCity =
                view.findViewById(R.id.etCity);

        AutoCompleteTextView etCountry =
                view.findViewById(R.id.etCountry);

        Button btnApply =
                view.findViewById(R.id.btnApplyFilter);

        Button btnReset =
                view.findViewById(R.id.btnResetFilter);

        ArrayAdapter<String> cityAdapter =
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_dropdown_item_1line,
                        cityList
                );

        etCity.setAdapter(cityAdapter);

        ArrayAdapter<String> countryAdapter =
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_dropdown_item_1line,
                        countryList
                );

        etCountry.setAdapter(countryAdapter);

        String[] sortOptions = {
                "Recommended (Sponsored first)",
                "Rating (High-Low)",
                "Rating (Low-High)",
                "Price (Low-High)",
                "Price (High-Low)",
                "Name (A-Z)",
                "Name (Z-A)"
        };

        ArrayAdapter<String> sortAdapter =
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_item,
                        sortOptions
                );

        sortAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
        );

        spinnerSortBy.setAdapter(sortAdapter);
        spinnerSortBy.setSelection(sortBy);

        if (minPrice >= 0) {
            etMinPrice.setText(String.valueOf(minPrice));
        }

        if (maxPrice >= 0) {
            etMaxPrice.setText(String.valueOf(maxPrice));
        }

        ratingBarFilter.setRating(minRating);

        etCity.setText(filterCity);
        etCountry.setText(filterCountry);

        llProfessions.removeAllViews();

        Set<String> uniqueProfessions = new HashSet<>();

        synchronized (originalServiceList) {
            for (Service service : originalServiceList) {
                if (service != null
                        && service.getProfession() != null
                        && !service.getProfession().trim().isEmpty()) {

                    uniqueProfessions.add(service.getProfession());
                }
            }
        }

        List<String> sortedProfessions =
                new ArrayList<>(uniqueProfessions);

        Collections.sort(
                sortedProfessions,
                String.CASE_INSENSITIVE_ORDER
        );

        for (String profession : sortedProfessions) {
            CheckBox checkBox = new CheckBox(this);

            checkBox.setText(profession);
            checkBox.setChecked(
                    selectedProfessions.contains(profession)
            );

            llProfessions.addView(checkBox);
        }

        AlertDialog dialog = builder.create();

        btnApply.setOnClickListener(v -> {
            if (!isSessionValid()) {
                dialog.dismiss();
                return;
            }

            Set<String> newSelectedProfessions =
                    new HashSet<>();

            for (int i = 0;
                 i < llProfessions.getChildCount();
                 i++) {

                View child = llProfessions.getChildAt(i);

                if (child instanceof CheckBox) {
                    CheckBox checkBox = (CheckBox) child;

                    if (checkBox.isChecked()) {
                        newSelectedProfessions.add(
                                checkBox.getText().toString()
                        );
                    }
                }
            }

            int newMinPrice = parseFilterPrice(
                    etMinPrice.getText().toString()
            );

            int newMaxPrice = parseFilterPrice(
                    etMaxPrice.getText().toString()
            );

            if (newMinPrice >= 0
                    && newMaxPrice >= 0
                    && newMinPrice > newMaxPrice) {

                Toast.makeText(
                        this,
                        "Minimum price cannot exceed maximum price.",
                        Toast.LENGTH_SHORT
                ).show();

                return;
            }

            selectedProfessions.clear();
            selectedProfessions.addAll(newSelectedProfessions);

            minPrice = newMinPrice;
            maxPrice = newMaxPrice;

            minRating = ratingBarFilter.getRating();

            sortBy = Math.max(
                    0,
                    spinnerSortBy.getSelectedItemPosition()
            );

            filterCity = etCity.getText().toString().trim();
            filterCountry = etCountry.getText().toString().trim();

            isFiltered =
                    !selectedProfessions.isEmpty()
                            || minPrice >= 0
                            || maxPrice >= 0
                            || minRating > 0
                            || !filterCity.isEmpty()
                            || !filterCountry.isEmpty()
                            || sortBy != 0;

            refreshDisplayedServices();

            dialog.dismiss();
        });

        btnReset.setOnClickListener(v -> {
            if (!isSessionValid()) {
                dialog.dismiss();
                return;
            }

            selectedProfessions.clear();

            minPrice = -1;
            maxPrice = -1;

            minRating = 0;

            filterCity = "";
            filterCountry = "";

            sortBy = 0;
            isFiltered = false;

            etMinPrice.setText("");
            etMaxPrice.setText("");

            ratingBarFilter.setRating(0);

            etCity.setText("");
            etCountry.setText("");

            spinnerSortBy.setSelection(0);

            for (int i = 0;
                 i < llProfessions.getChildCount();
                 i++) {

                View child = llProfessions.getChildAt(i);

                if (child instanceof CheckBox) {
                    ((CheckBox) child).setChecked(false);
                }
            }

            refreshDisplayedServices();
        });

        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams
                            .SOFT_INPUT_ADJUST_RESIZE
            );
        }
    }

    private int parseFilterPrice(String value) {
        if (value == null || value.trim().isEmpty()) {
            return -1;
        }

        try {
            int parsed = Integer.parseInt(value.trim());

            if (parsed < 0) {
                return -1;
            }

            return parsed;

        } catch (NumberFormatException error) {
            return -1;
        }
    }

    private void setupSearch() {
        if (etSearch == null) {
            return;
        }

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after
            ) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count
            ) {
                if (!isSessionValid()) {
                    return;
                }

                filterServices(
                        s != null ? s.toString() : ""
                );
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void filterServices(String query) {
        if (!isSessionValid() || serviceAdapter == null) {
            return;
        }

        List<Service> filtered = getBaseFilteredServices();

        if (query != null && !query.trim().isEmpty()) {
            filtered = ServiceSearchFilter.filter(
                    filtered,
                    query
            );
        }

        applySorting(filtered);

        synchronized (serviceList) {
            serviceList.clear();
            serviceList.addAll(filtered);
        }

        serviceAdapter.updateList(
                new ArrayList<>(filtered)
        );

        updateEmptyView();
        addMarkersToMap();
    }

    private void setupBottomNavigation() {
        if (bottomNavigationView == null) {
            return;
        }

        bottomNavigationView.setOnNavigationItemSelectedListener(item -> {
            if (!isSessionValid()) {
                return false;
            }

            int id = item.getItemId();

            if (id == R.id.nav_home) {
                return true;
            }

            if (id == R.id.nav_chats) {
                startActivity(
                        new Intent(this, ChatListActivity.class)
                );
                return true;
            }

            if (id == R.id.nav_add) {
                startActivity(
                        new Intent(this, AddPostActivity.class)
                );
                return true;
            }

            if (id == R.id.nav_profile) {
                startActivity(
                        new Intent(this, ProfileActivity.class)
                );
                return true;
            }

            return false;
        });

        bottomNavigationView.setSelectedItemId(
                R.id.nav_home
        );
    }

    private void setupItemClickListener() {
        if (serviceAdapter == null) {
            return;
        }

        serviceAdapter.setOnItemClickListener(position -> {
            if (!isSessionValid()) {
                return;
            }

            synchronized (serviceList) {
                if (position < 0
                        || position >= serviceList.size()) {
                    return;
                }

                Service service = serviceList.get(position);

                if (service != null) {
                    openServiceDetail(service);
                }
            }
        });
    }

    private void setupLongClickListener() {
        if (serviceAdapter == null) {
            return;
        }

        serviceAdapter.setOnItemLongClickListener(position -> {
            if (!isSessionValid()) {
                return;
            }

            FirebaseUser currentUser =
                    FirebaseAuth.getInstance().getCurrentUser();

            String currentUserId = currentUser != null
                    ? currentUser.getUid()
                    : null;

            synchronized (serviceList) {
                if (position < 0
                        || position >= serviceList.size()) {
                    return;
                }

                Service service = serviceList.get(position);

                if (service == null || currentUserId == null) {
                    return;
                }

                if (!currentUserId.equals(service.getUserId())) {
                    Toast.makeText(
                            this,
                            "This is not your service",
                            Toast.LENGTH_SHORT
                    ).show();

                    return;
                }

                showRenameDeleteDialog(service, position);
            }
        });
    }

    private boolean isServiceOwnedByCurrentUser(Service service) {
        if (!isSessionValid() || service == null) {
            return false;
        }

        FirebaseUser currentUser =
                FirebaseAuth.getInstance().getCurrentUser();

        return currentUser != null
                && service.getUserId() != null
                && currentUser.getUid().equals(service.getUserId());
    }

    private void showRenameDeleteDialog(
            Service service,
            int position
    ) {
        if (!isServiceOwnedByCurrentUser(service)) {
            return;
        }

        String[] options = {
                "Edit",
                "Delete"
        };

        new AlertDialog.Builder(this)
                .setTitle(service.getName())
                .setItems(options, (dialog, which) -> {
                    if (!isServiceOwnedByCurrentUser(service)) {
                        return;
                    }

                    if (which == 0) {
                        Intent intent = new Intent(
                                HomeActivity.this,
                                AddPostActivity.class
                        );

                        intent.putExtra("serviceId", service.getId());
                        intent.putExtra("name", service.getName());
                        intent.putExtra("profession", service.getProfession());
                        intent.putExtra("description", service.getDescription());
                        intent.putExtra("price", service.getPrice());
                        intent.putExtra("priceType", service.getPriceType());
                        intent.putExtra("country", service.getCountry());
                        intent.putExtra("city", service.getCity());
                        intent.putExtra("imageUrl", service.getImageUrl());

                        startActivity(intent);

                    } else if (which == 1) {
                        showDeleteConfirmation(service, position);
                    }
                })
                .show();
    }

    private void showRenameDialog(
            Service service,
            int position
    ) {
        if (!isServiceOwnedByCurrentUser(service)) {
            return;
        }

        EditText input = new EditText(this);

        input.setText(service.getName());
        input.setPadding(32, 16, 32, 16);

        new AlertDialog.Builder(this)
                .setTitle("Rename Service")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    if (!isServiceOwnedByCurrentUser(service)) {
                        return;
                    }

                    String newName = input.getText()
                            .toString()
                            .trim();

                    if (newName.isEmpty()) {
                        Toast.makeText(
                                this,
                                "Name cannot be empty",
                                Toast.LENGTH_SHORT
                        ).show();

                        return;
                    }

                    if (service.getId() == null
                            || service.getId().trim().isEmpty()) {
                        Toast.makeText(
                                this,
                                "Invalid service ID.",
                                Toast.LENGTH_SHORT
                        ).show();

                        return;
                    }

                    final String requestUid = authenticatedUid;

                    FirebaseFirestore.getInstance()
                            .collection("services")
                            .document(service.getId())
                            .update("name", newName)
                            .addOnSuccessListener(unused -> {
                                if (!isSessionValidFor(requestUid)
                                        || !requestUid.equals(service.getUserId())) {
                                    return;
                                }

                                service.setName(newName);

                                refreshDisplayedServices();

                                Toast.makeText(
                                        this,
                                        "Renamed!",
                                        Toast.LENGTH_SHORT
                                ).show();
                            })
                            .addOnFailureListener(error -> {
                                if (!isSessionValidFor(requestUid)) {
                                    return;
                                }

                                Toast.makeText(
                                        this,
                                        "Rename failed: "
                                                + error.getMessage(),
                                        Toast.LENGTH_LONG
                                ).show();
                            });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showDeleteConfirmation(
            Service service,
            int position
    ) {
        if (!isServiceOwnedByCurrentUser(service)) {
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
                .setPositiveButton("Delete", (d, which) -> {
                    if (!isServiceOwnedByCurrentUser(service)) {
                        return;
                    }

                    if (firebaseService == null) {
                        return;
                    }

                    if (service.getId() == null
                            || service.getId().trim().isEmpty()) {
                        Toast.makeText(
                                this,
                                "Invalid service ID.",
                                Toast.LENGTH_SHORT
                        ).show();

                        return;
                    }

                    final String requestUid = authenticatedUid;

                    firebaseService.deleteService(
                            service.getId(),
                            new FirebaseService.OnDeleteListener() {

                                @Override
                                public void onSuccess() {
                                    runOnUiThread(() -> {
                                        if (!isSessionValidFor(requestUid)
                                                || !requestUid.equals(service.getUserId())) {
                                            return;
                                        }

                                        synchronized (serviceList) {
                                            serviceList.remove(service);
                                        }

                                        synchronized (originalServiceList) {
                                            originalServiceList.remove(service);
                                        }

                                        synchronized (sponsoredServiceIds) {
                                            sponsoredServiceIds.remove(
                                                    service.getId()
                                            );
                                        }

                                        refreshDisplayedServices();

                                        Toast.makeText(
                                                HomeActivity.this,
                                                "Deleted!",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    });
                                }

                                @Override
                                public void onFailure(String error) {
                                    runOnUiThread(() -> {
                                        if (!isSessionValidFor(requestUid)) {
                                            return;
                                        }

                                        Toast.makeText(
                                                HomeActivity.this,
                                                "Delete failed: " + error,
                                                Toast.LENGTH_LONG
                                        ).show();
                                    });
                                }
                            }
                    );
                })
                .setNegativeButton("Cancel", null)
                .create();

        dialog.show();

        try {
            int orangeColor = ContextCompat.getColor(
                    this,
                    android.R.color.holo_orange_dark
            );

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setTextColor(orangeColor);

        } catch (Exception error) {
            android.util.Log.w(
                    TAG,
                    "Could not style delete button.",
                    error
            );
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (mMap != null) {
            mMap.clear();
            mMap = null;
        }

        markerServiceMap.clear();
    }
}
