
package com.example.goprox;

import android.util.Log;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.List;

public class FirebaseService {

    private static final String TAG = "FirebaseService";
    private static final int DELETE_BATCH_SIZE = 450;

    private final FirebaseFirestore db;

    public interface ServiceCallback {
        void onCallback(List<Service> services);
    }

    public interface ServiceResultCallback {
        void onSuccess(List<Service> services);

        void onFailure(Exception error);
    }

    public interface OnDeleteListener {
        void onSuccess();

        void onFailure(String error);
    }

    public FirebaseService() {
        db = FirebaseFirestore.getInstance();
    }

    public void getAllServices(ServiceCallback callback) {
        if (callback == null) {
            return;
        }

        getAllServicesWithResult(new ServiceResultCallback() {
            @Override
            public void onSuccess(List<Service> services) {
                callback.onCallback(services);
            }

            @Override
            public void onFailure(Exception error) {
                Log.e(TAG, "Failed to load services", error);
                callback.onCallback(new ArrayList<>());
            }
        });
    }

    public void getAllServicesWithResult(ServiceResultCallback callback) {
        if (callback == null) {
            return;
        }

        db.collection("services")
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<Service> services = new ArrayList<>();

                    if (snapshot != null) {
                        for (QueryDocumentSnapshot document : snapshot) {
                            Service service = parseQueryDocument(document);

                            if (service != null) {
                                services.add(service);
                            }
                        }
                    }

                    callback.onSuccess(services);
                })
                .addOnFailureListener(callback::onFailure);
    }

    public void getAllServicesWithTags(ServiceCallback callback) {
        getAllServices(callback);
    }

    public void getServiceById(String serviceId, ServiceCallback callback) {
        if (callback == null) {
            return;
        }

        if (serviceId == null || serviceId.trim().isEmpty()) {
            callback.onCallback(new ArrayList<>());
            return;
        }

        db.collection("services")
                .document(serviceId.trim())
                .get()
                .addOnSuccessListener(document -> {
                    List<Service> services = new ArrayList<>();

                    if (document != null && document.exists()) {
                        Service service = parseDocumentSnapshot(document);

                        if (service != null) {
                            services.add(service);
                        }
                    }

                    callback.onCallback(services);
                })
                .addOnFailureListener(error -> {
                    Log.e(TAG, "Failed to load service: " + serviceId, error);
                    callback.onCallback(new ArrayList<>());
                });
    }

    public void deleteService(String serviceId, OnDeleteListener listener) {
        if (serviceId == null || serviceId.trim().isEmpty()) {
            notifyDeleteFailure(listener, "Service ID is missing");
            return;
        }

        FirebaseUser currentUser =
                FirebaseAuth.getInstance().getCurrentUser();

        if (currentUser == null) {
            notifyDeleteFailure(listener, "User not signed in");
            return;
        }

        String currentUserId = currentUser.getUid();

        db.collection("services")
                .document(serviceId.trim())
                .get()
                .addOnSuccessListener(document -> {
                    if (document == null || !document.exists()) {
                        notifyDeleteFailure(listener, "Service not found");
                        return;
                    }

                    String ownerId = readString(document, "userId");

                    if (ownerId == null || !ownerId.equals(currentUserId)) {
                        notifyDeleteFailure(
                                listener,
                                "You can delete only your own service"
                        );
                        return;
                    }

                    document.getReference()
                            .delete()
                            .addOnSuccessListener(unused -> {
                                if (listener != null) {
                                    listener.onSuccess();
                                }
                            })
                            .addOnFailureListener(error -> {
                                Log.e(TAG, "Failed to delete service", error);

                                notifyDeleteFailure(
                                        listener,
                                        getErrorMessage(error, "Delete failed")
                                );
                            });
                })
                .addOnFailureListener(error -> {
                    Log.e(TAG, "Failed to verify service ownership", error);

                    notifyDeleteFailure(
                            listener,
                            getErrorMessage(
                                    error,
                                    "Could not verify service ownership"
                            )
                    );
                });
    }

    /**
     * Deletes only services owned by the currently signed-in user.
     *
     * Deletion is divided into smaller batches because Firestore
     * limits the number of writes in a single WriteBatch.
     */
    public void deleteMyServices(OnDeleteListener listener) {
        FirebaseUser currentUser =
                FirebaseAuth.getInstance().getCurrentUser();

        if (currentUser == null) {
            notifyDeleteFailure(listener, "User not signed in");
            return;
        }

        String currentUserId = currentUser.getUid();

        db.collection("services")
                .whereEqualTo("userId", currentUserId)
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (snapshot == null || snapshot.isEmpty()) {
                        if (listener != null) {
                            listener.onSuccess();
                        }
                        return;
                    }

                    commitDeleteBatch(
                            snapshot.getDocuments(),
                            0,
                            listener
                    );
                })
                .addOnFailureListener(error -> {
                    Log.e(TAG, "Failed to load user's services", error);

                    notifyDeleteFailure(
                            listener,
                            getErrorMessage(
                                    error,
                                    "Failed to load your services"
                            )
                    );
                });
    }

    private void commitDeleteBatch(
            List<? extends DocumentSnapshot> documents,
            int startIndex,
            OnDeleteListener listener
    ) {
        if (startIndex >= documents.size()) {
            if (listener != null) {
                listener.onSuccess();
            }
            return;
        }

        int endIndex = Math.min(
                startIndex + DELETE_BATCH_SIZE,
                documents.size()
        );

        WriteBatch batch = db.batch();

        for (int i = startIndex; i < endIndex; i++) {
            DocumentReference reference =
                    documents.get(i).getReference();

            batch.delete(reference);
        }

        batch.commit()
                .addOnSuccessListener(unused -> {
                    commitDeleteBatch(
                            documents,
                            endIndex,
                            listener
                    );
                })
                .addOnFailureListener(error -> {
                    Log.e(
                            TAG,
                            "Failed to commit service deletion batch",
                            error
                    );

                    notifyDeleteFailure(
                            listener,
                            getErrorMessage(
                                    error,
                                    "Failed to delete your services. "
                                            + "Some services may already have been deleted."
                            )
                    );
                });
    }

    /**
     * Bulk deletion of every user's services is intentionally disabled.
     */
    public void deleteAllServices(OnDeleteListener listener) {
        notifyDeleteFailure(
                listener,
                "Deleting every user's services is disabled for safety. "
                        + "Use deleteMyServices() instead."
        );
    }

    private Service parseQueryDocument(QueryDocumentSnapshot document) {
        if (document == null) {
            return null;
        }

        return parseData(document.getId(), document);
    }

    private Service parseDocumentSnapshot(DocumentSnapshot document) {
        if (document == null) {
            return null;
        }

        return parseData(document.getId(), document);
    }

    private Service parseData(
            String serviceId,
            DocumentSnapshot document
    ) {
        if (document == null) {
            return null;
        }

        try {
            String name = readString(document, "name");
            String profession = readString(document, "profession");
            String description = readString(document, "description");

            Object rawPrice = document.get("price");
            String price = ServicePriceParser.toPriceString(rawPrice);

            String priceType = readString(document, "priceType");

            Double rating = readDouble(document, "rating");
            Long ratingCountLong = readLong(document, "ratingCount");
            Boolean ratingVerified =
                    document.getBoolean("ratingVerified");

            String userId = readString(document, "userId");

            List<String> tags = readStringList(document.get("tags"));

            String imageUrl = readString(document, "imageUrl");
            String country = readString(document, "country");
            String city = readString(document, "city");

            Double latitude = readDouble(document, "latitude");
            Double longitude = readDouble(document, "longitude");

            int ratingCount = 0;

            if (ratingCountLong != null) {
                ratingCount = (int) Math.min(
                        Integer.MAX_VALUE,
                        Math.max(0L, ratingCountLong)
                );
            }

            float ratingValue = rating != null
                    ? rating.floatValue()
                    : 0f;

            if (!Float.isFinite(ratingValue)) {
                ratingValue = 0f;
            }

            ratingValue = Math.max(
                    0f,
                    Math.min(5f, ratingValue)
            );

            double latitudeValue = latitude != null ? latitude : 0.0;
            double longitudeValue = longitude != null ? longitude : 0.0;

            if (latitudeValue < -90.0 || latitudeValue > 90.0) {
                latitudeValue = 0.0;
            }

            if (longitudeValue < -180.0 || longitudeValue > 180.0) {
                longitudeValue = 0.0;
            }

            Service service = new Service(
                    serviceId,
                    name != null ? name : "Unknown",
                    profession != null ? profession : "Unknown",
                    description != null ? description : "",
                    price,
                    ratingValue,
                    ratingCount,
                    imageUrl,
                    userId != null ? userId : "",
                    tags,
                    latitudeValue,
                    longitudeValue,
                    country,
                    city
            );

            service.setRatingVerified(
                    Boolean.TRUE.equals(ratingVerified)
            );

            if (priceType != null && !priceType.trim().isEmpty()) {
                service.setPriceType(priceType);
            }

            return service;

        } catch (Exception error) {
            Log.e(
                    TAG,
                    "Failed to parse service document: " + serviceId,
                    error
            );

            return null;
        }
    }

    private String readString(
            DocumentSnapshot document,
            String field
    ) {
        Object value = document.get(field);

        return value instanceof String
                ? (String) value
                : null;
    }

    private Double readDouble(
            DocumentSnapshot document,
            String field
    ) {
        Object value = document.get(field);

        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();

            return Double.isFinite(number) ? number : null;
        }

        if (value instanceof String) {
            try {
                double number = Double.parseDouble(
                        ((String) value).trim()
                );

                return Double.isFinite(number) ? number : null;

            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        return null;
    }

    private Long readLong(
            DocumentSnapshot document,
            String field
    ) {
        Object value = document.get(field);

        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long) {
            return ((Number) value).longValue();
        }

        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();

            if (!Double.isFinite(number)
                    || number < Long.MIN_VALUE
                    || number > Long.MAX_VALUE) {
                return null;
            }

            return ((Number) value).longValue();
        }

        if (value instanceof String) {
            try {
                return Long.parseLong(((String) value).trim());

            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        return null;
    }

    private List<String> readStringList(Object rawTags) {
        List<String> result = new ArrayList<>();

        if (!(rawTags instanceof List<?>)) {
            return result;
        }

        for (Object item : (List<?>) rawTags) {
            if (item instanceof String) {
                String tag = ((String) item).trim();

                if (!tag.isEmpty()) {
                    result.add(tag);
                }
            }
        }

        return result;
    }

    private void notifyDeleteFailure(
            OnDeleteListener listener,
            String message
    ) {
        if (listener != null) {
            listener.onFailure(message);
        }
    }

    private String getErrorMessage(
            Exception error,
            String fallback
    ) {
        if (error == null
                || error.getMessage() == null
                || error.getMessage().trim().isEmpty()) {
            return fallback;
        }

        return error.getMessage();
    }
}
