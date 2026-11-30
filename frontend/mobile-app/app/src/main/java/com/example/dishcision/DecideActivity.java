package com.example.dishcision;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.dishcision.network.ApiClient;
import com.example.dishcision.network.DishModel;
import com.example.dishcision.network.DishesResponse;
import com.example.dishcision.network.FoodDecideRequest;
import com.example.dishcision.network.FoodDecideResponse;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DecideActivity extends AppCompatActivity {

    private ImageView btnNotification;

    private WheelView wheelView;
    private RelativeLayout btnSpinCenter;

    private TextView btnDecreaseItem;
    private TextView btnIncreaseItem;
    private TextView tvItemCountDisplay;
    private TextView tvDishCountBadge;

    private View btnAiSuggest;
    private TextView chip3Items;
    private TextView chip5Items;
    private TextView chip8Items;
    private TextView chip10Items;
    private TextView chip12Items;
    private TextView chip15Items;

    private EditText edtDishList;
    private TextView btnClearDishList;
    private RelativeLayout btnUpdateWheel;
    private TextView tvBtnUpdateWheel;

    private final List<String> backendDishPool = new ArrayList<>();
    private final List<String> currentDishes = new ArrayList<>();
    private final Random random = new Random();

    private ActivityResultLauncher<String[]> locationPermissionLauncher;
    private Double currentGpsLat = null;
    private Double currentGpsLng = null;
    private double selectedDistanceKm = 3.0;
    private TextView activeTvGpsStatus = null;
    private TextView activeBtnEnableGps = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_decide);

        View mainDecide = findViewById(R.id.main_decide);
        View bottomNav = findViewById(R.id.bottomNavigation);
        ScrollView scrollContent = findViewById(R.id.scrollContent);

        setupLocationLauncher();
        ApiClient.init(this);
        initViews();

        ViewCompat.setOnApplyWindowInsetsListener(mainDecide, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            boolean isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime());
            int bottomPadding = Math.max(systemBars.bottom, ime.bottom);
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, bottomPadding);
            if (bottomNav != null) {
                bottomNav.setVisibility(isImeVisible ? View.GONE : View.VISIBLE);
            }
            if (isImeVisible && scrollContent != null && edtDishList != null && edtDishList.hasFocus()) {
                scrollContent.post(() -> {
                    if (scrollContent.getChildCount() > 0) {
                        scrollContent.smoothScrollTo(0, scrollContent.getChildAt(0).getBottom());
                    }
                });
            }
            return insets;
        });

        setupListeners();
        updateUI();
        fetchDishesFromBackend();
    }

    private void initViews() {
        btnNotification = findViewById(R.id.btnNotification);

        wheelView = findViewById(R.id.wheelView);
        btnSpinCenter = findViewById(R.id.btnSpinCenter);

        btnDecreaseItem = findViewById(R.id.btnDecreaseItem);
        btnIncreaseItem = findViewById(R.id.btnIncreaseItem);
        tvItemCountDisplay = findViewById(R.id.tvItemCountDisplay);
        tvDishCountBadge = findViewById(R.id.tvDishCountBadge);

        btnAiSuggest = findViewById(R.id.btnAiSuggest);
        chip3Items = findViewById(R.id.chip3Items);
        chip5Items = findViewById(R.id.chip5Items);
        chip8Items = findViewById(R.id.chip8Items);
        chip10Items = findViewById(R.id.chip10Items);
        chip12Items = findViewById(R.id.chip12Items);
        chip15Items = findViewById(R.id.chip15Items);

        edtDishList = findViewById(R.id.edtDishList);
        btnClearDishList = findViewById(R.id.btnClearDishList);
        btnUpdateWheel = findViewById(R.id.btnUpdateWheel);
        tvBtnUpdateWheel = findViewById(R.id.tvBtnUpdateWheel);
    }

    private void fetchDishesFromBackend() {
        ApiClient.getApiService().getDishes(null, null, null, 50).enqueue(new Callback<DishesResponse>() {
            @Override
            public void onResponse(@NonNull Call<DishesResponse> call, @NonNull Response<DishesResponse> response) {
                if (isFinishing() || isDestroyed()) return;
                if (response.isSuccessful() && response.body() != null && response.body().data != null) {
                    backendDishPool.clear();
                    for (DishModel dish : response.body().data) {
                        if (dish != null && dish.name != null && !dish.name.trim().isEmpty()) {
                            String clean = dish.name.trim();
                            if (!backendDishPool.contains(clean)) {
                                backendDishPool.add(clean);
                            }
                        }
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<DishesResponse> call, @NonNull Throwable t) {}
        });
    }

    private void updateUI() {
        int count = currentDishes.size();

        if (edtDishList != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < currentDishes.size(); i++) {
                sb.append(currentDishes.get(i));
                if (i < currentDishes.size() - 1) sb.append("\n");
            }
            edtDishList.setText(sb.toString());
            edtDishList.setSelection(edtDishList.getText().length());
        }

        if (tvItemCountDisplay != null) {
            tvItemCountDisplay.setText(count + " món");
        }
        if (tvDishCountBadge != null) {
            tvDishCountBadge.setText(count + " món đã nhập");
        }

        if (wheelView != null) {
            wheelView.setItems(currentDishes);
            wheelView.setRotation(0f);
        }

        updateChipStyles(count);
    }

    private void updateChipStyles(int activeCount) {
        setChipStyle(chip3Items, activeCount == 3);
        setChipStyle(chip5Items, activeCount == 5);
        setChipStyle(chip8Items, activeCount == 8);
        setChipStyle(chip10Items, activeCount == 10);
        setChipStyle(chip12Items, activeCount == 12);
        setChipStyle(chip15Items, activeCount == 15);
    }

    private void setChipStyle(TextView chip, boolean isActive) {
        if (chip == null) return;
        if (isActive) {
            chip.setBackgroundResource(R.drawable.bg_chip_active);
            chip.setTextColor(ContextCompat.getColor(this, R.color.white));
            chip.setTypeface(null, Typeface.BOLD);
        } else {
            chip.setBackgroundResource(R.drawable.bg_chip_inactive);
            chip.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            chip.setTypeface(null, Typeface.NORMAL);
        }
    }

    private void setDishPresetCount(int count) {
        if (count > 15) {
            Toast.makeText(this, "Bạn đã đạt giới hạn vòng quay", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> pool = new ArrayList<>(backendDishPool);
        java.util.Collections.shuffle(pool, random);

        String[] fallbackDishes = {
                "Phở bò", "Bún chả", "Cơm tấm", "Bánh mì", "Bún bò Huế",
                "Hủ tiếu", "Mì Quảng", "Bánh cuốn", "Bún đậu mắm tôm", "Cơm gà",
                "Gỏi cuốn", "Bánh xèo", "Cháo sườn", "Lẩu Thái", "Nướng BBQ"
        };
        List<String> extraPool = new ArrayList<>(java.util.Arrays.asList(fallbackDishes));
        java.util.Collections.shuffle(extraPool, random);
        for (String extra : extraPool) {
            if (!pool.contains(extra)) {
                pool.add(extra);
            }
        }

        currentDishes.clear();
        for (int i = 0; i < count && i < pool.size(); i++) {
            currentDishes.add(pool.get(i));
        }
        updateUI();
        Toast.makeText(this, "Đã chọn ngẫu nhiên " + currentDishes.size() + " món ăn vào vòng quay!", Toast.LENGTH_SHORT).show();
    }

    private void setupListeners() {
        if (btnAiSuggest != null) {
            btnAiSuggest.setOnClickListener(v -> showAiSuggestDialog());
        }

        if (chip3Items != null) chip3Items.setOnClickListener(v -> setDishPresetCount(3));
        if (chip5Items != null) chip5Items.setOnClickListener(v -> setDishPresetCount(5));
        if (chip8Items != null) chip8Items.setOnClickListener(v -> setDishPresetCount(8));
        if (chip10Items != null) chip10Items.setOnClickListener(v -> setDishPresetCount(10));
        if (chip12Items != null) chip12Items.setOnClickListener(v -> setDishPresetCount(12));
        if (chip15Items != null) chip15Items.setOnClickListener(v -> setDishPresetCount(15));

        if (btnDecreaseItem != null) {
            btnDecreaseItem.setOnClickListener(v -> {
                if (currentDishes.size() > 2) {
                    currentDishes.remove(currentDishes.size() - 1);
                    updateUI();
                    Toast.makeText(this, "Hiện có " + currentDishes.size() + " món trên vòng quay", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Tối thiểu 2 món trên vòng quay!", Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (btnIncreaseItem != null) {
            btnIncreaseItem.setOnClickListener(v -> {
                if (currentDishes.size() >= 15) {
                    Toast.makeText(this, "Bạn đã đạt giới hạn vòng quay", Toast.LENGTH_SHORT).show();
                    return;
                }
                String added = null;
                for (String candidate : backendDishPool) {
                    if (!currentDishes.contains(candidate)) {
                        added = candidate;
                        break;
                    }
                }
                if (added == null) {
                    Toast.makeText(this, "Đã thêm hết món từ hệ thống, bạn có thể nhập thêm ở danh sách bên dưới", Toast.LENGTH_SHORT).show();
                    return;
                }
                currentDishes.add(added);
                updateUI();
                Toast.makeText(this, "Hiện có " + currentDishes.size() + " món trên vòng quay", Toast.LENGTH_SHORT).show();
            });
        }

        if (btnClearDishList != null) {
            btnClearDishList.setOnClickListener(v -> {
                currentDishes.clear();
                updateUI();
                if (edtDishList != null) {
                    edtDishList.requestFocus();
                }
                Toast.makeText(this, "Đã xóa tất cả danh sách món ăn!", Toast.LENGTH_SHORT).show();
            });
        }

        View.OnClickListener updateListener = v -> applyTypedDishes();
        if (btnUpdateWheel != null) btnUpdateWheel.setOnClickListener(updateListener);
        if (tvBtnUpdateWheel != null) tvBtnUpdateWheel.setOnClickListener(updateListener);

        if (btnSpinCenter != null) {
            btnSpinCenter.setOnClickListener(v -> performSpinWheel());
        }

        if (btnNotification != null) {
            btnNotification.setOnClickListener(v -> startActivity(new Intent(this, NotificationsActivity.class)));
        }
        BottomNavHelper.bind(this, BottomNavHelper.TAB_DECIDE);
    }

    private void setupLocationLauncher() {
        locationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> {
                    boolean fine = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION));
                    boolean coarse = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_COARSE_LOCATION));
                    if (fine || coarse) {
                        fetchCurrentGpsLocation();
                    } else {
                        Toast.makeText(this, "Vui lòng cấp quyền vị trí để AI tìm quán gần bạn", Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isLocationEnabled() {
        LocationManager locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) return false;
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    private void requestLocationAccess() {
        if (!hasLocationPermission()) {
            if (locationPermissionLauncher != null) {
                locationPermissionLauncher.launch(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                });
            }
        } else if (!isLocationEnabled()) {
            Toast.makeText(this, "Vui lòng bật định vị GPS trong cài đặt", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } else {
            fetchCurrentGpsLocation();
        }
    }

    private void fetchCurrentGpsLocation() {
        if (!hasLocationPermission()) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Location loc = null;
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            }
            if (loc == null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
            if (loc != null) {
                currentGpsLat = loc.getLatitude();
                currentGpsLng = loc.getLongitude();
                updateGpsViewsState(true);
            } else {
                try {
                    String provider = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
                    lm.requestSingleUpdate(provider, new android.location.LocationListener() {
                        @Override
                        public void onLocationChanged(@NonNull Location location) {
                            currentGpsLat = location.getLatitude();
                            currentGpsLng = location.getLongitude();
                            updateGpsViewsState(true);
                        }

                        @Override
                        public void onStatusChanged(String provider, int status, Bundle extras) {}

                        @Override
                        public void onProviderEnabled(@NonNull String provider) {}

                        @Override
                        public void onProviderDisabled(@NonNull String provider) {}
                    }, null);
                } catch (Exception ignored) {}
            }
        } catch (SecurityException ignored) {}
    }

    private void updateGpsViewsState(boolean hasLocation) {
        if (activeTvGpsStatus != null) {
            if (hasLocation) {
                activeTvGpsStatus.setText("Đã xác định vị trí hiện tại của bạn");
                activeTvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.primary));
            } else {
                activeTvGpsStatus.setText("Vui lòng bật định vị GPS để nhận vị trí chính xác");
                activeTvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            }
        }
        if (activeBtnEnableGps != null) {
            activeBtnEnableGps.setText(hasLocation ? "Cập nhật lại" : "Bật định vị");
        }
    }

    private void showAiSuggestDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View dialogView = getLayoutInflater().inflate(R.layout.layout_dialog_ai_suggest, null);
        dialog.setContentView(dialogView);
        // Mở full chiều cao + thu theo bàn phím để cuộn xem hết kết quả
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);

        ImageView btnCloseAiDialog = dialogView.findViewById(R.id.btnCloseAiDialog);
        TextView tvGpsStatus = dialogView.findViewById(R.id.tvGpsStatus);
        TextView btnEnableGps = dialogView.findViewById(R.id.btnEnableGps);
        EditText edtAiFoodPreference = dialogView.findViewById(R.id.edtAiFoodPreference);
        EditText edtAiCraving = dialogView.findViewById(R.id.edtAiCraving);

        TextView chipDist1 = dialogView.findViewById(R.id.chipDist1);
        TextView chipDist2 = dialogView.findViewById(R.id.chipDist2);
        TextView chipDist3 = dialogView.findViewById(R.id.chipDist3);
        TextView chipDist5 = dialogView.findViewById(R.id.chipDist5);
        TextView chipDist10 = dialogView.findViewById(R.id.chipDist10);

        RelativeLayout btnCallGemini = dialogView.findViewById(R.id.btnCallGemini);
        TextView tvBtnCallGemini = dialogView.findViewById(R.id.tvBtnCallGemini);
        ProgressBar pbAiLoading = dialogView.findViewById(R.id.pbAiLoading);
        LinearLayout containerAiResults = dialogView.findViewById(R.id.containerAiResults);

        LinearLayout cardAiItem1 = dialogView.findViewById(R.id.cardAiItem1);
        TextView tvAiDish1 = dialogView.findViewById(R.id.tvAiDish1);
        TextView tvAiRestaurant1 = dialogView.findViewById(R.id.tvAiRestaurant1);
        TextView tvAiAddress1 = dialogView.findViewById(R.id.tvAiAddress1);
        TextView tvAiReason1 = dialogView.findViewById(R.id.tvAiReason1);
        LinearLayout btnDirections1 = dialogView.findViewById(R.id.btnDirections1);

        LinearLayout cardAiItem2 = dialogView.findViewById(R.id.cardAiItem2);
        TextView tvAiDish2 = dialogView.findViewById(R.id.tvAiDish2);
        TextView tvAiRestaurant2 = dialogView.findViewById(R.id.tvAiRestaurant2);
        TextView tvAiAddress2 = dialogView.findViewById(R.id.tvAiAddress2);
        TextView tvAiReason2 = dialogView.findViewById(R.id.tvAiReason2);
        LinearLayout btnDirections2 = dialogView.findViewById(R.id.btnDirections2);

        LinearLayout cardAiItem3 = dialogView.findViewById(R.id.cardAiItem3);
        TextView tvAiDish3 = dialogView.findViewById(R.id.tvAiDish3);
        TextView tvAiRestaurant3 = dialogView.findViewById(R.id.tvAiRestaurant3);
        TextView tvAiAddress3 = dialogView.findViewById(R.id.tvAiAddress3);
        TextView tvAiReason3 = dialogView.findViewById(R.id.tvAiReason3);
        LinearLayout btnDirections3 = dialogView.findViewById(R.id.btnDirections3);

        RelativeLayout btnApplyAiToWheel = dialogView.findViewById(R.id.btnApplyAiToWheel);
        ImageView[] aiStars = {
                dialogView.findViewById(R.id.aiStar1),
                dialogView.findViewById(R.id.aiStar2),
                dialogView.findViewById(R.id.aiStar3),
                dialogView.findViewById(R.id.aiStar4),
                dialogView.findViewById(R.id.aiStar5)
        };
        TextView tvAiRatingLabel = dialogView.findViewById(R.id.tvAiRatingLabel);
        final String[] ratingDescriptions = {
                "Hoàn toàn không phù hợp",
                "Khá không phù hợp",
                "Chấp nhận được",
                "Khá phù hợp",
                "Rất phù hợp"
        };
        final int[] lastAiRequestId = {0};

        activeTvGpsStatus = tvGpsStatus;
        activeBtnEnableGps = btnEnableGps;
        dialog.setOnDismissListener(d -> {
            activeTvGpsStatus = null;
            activeBtnEnableGps = null;
        });

        if (hasLocationPermission() && isLocationEnabled()) {
            fetchCurrentGpsLocation();
        } else {
            updateGpsViewsState(false);
        }

        if (btnEnableGps != null) {
            btnEnableGps.setOnClickListener(v -> requestLocationAccess());
        }

        TextView[] distChips = {chipDist1, chipDist2, chipDist3, chipDist5, chipDist10};
        int[] distValues = {1, 2, 3, 5, 10};

        Runnable updateChipsUi = () -> {
            for (int i = 0; i < distChips.length; i++) {
                TextView chip = distChips[i];
                if (chip == null) continue;
                if (distValues[i] == selectedDistanceKm) {
                    chip.setBackgroundResource(R.drawable.bg_chip_active);
                    chip.setTextColor(ContextCompat.getColor(DecideActivity.this, R.color.white));
                    chip.setTypeface(null, Typeface.BOLD);
                } else {
                    chip.setBackgroundResource(R.drawable.bg_favorite_search);
                    chip.setTextColor(ContextCompat.getColor(DecideActivity.this, R.color.text_dark));
                    chip.setTypeface(null, Typeface.NORMAL);
                }
            }
        };
        updateChipsUi.run();

        for (int i = 0; i < distChips.length; i++) {
            final int val = distValues[i];
            if (distChips[i] != null) {
                distChips[i].setOnClickListener(v -> {
                    selectedDistanceKm = val;
                    updateChipsUi.run();
                });
            }
        }

        for (int i = 0; i < aiStars.length; i++) {
            final int starValue = i + 1;
            if (aiStars[i] != null) {
                aiStars[i].setOnClickListener(v -> {
                    applyAiStarRating(aiStars, tvAiRatingLabel, ratingDescriptions, starValue);
                    if (lastAiRequestId[0] > 0) {
                        String authHeader = ApiClient.getAuthHeader(DecideActivity.this);
                        if (!authHeader.isEmpty()) {
                            java.util.Map<String, Object> body = new java.util.HashMap<>();
                            body.put("rating", starValue);
                            body.put("comment", ratingDescriptions[starValue - 1]);
                            ApiClient.getApiService().submitAiFeedback(authHeader, lastAiRequestId[0], body)
                                    .enqueue(new Callback<com.example.dishcision.network.AuthResponse>() {
                                        @Override
                                        public void onResponse(@NonNull Call<com.example.dishcision.network.AuthResponse> call,
                                                               @NonNull Response<com.example.dishcision.network.AuthResponse> response) {
                                            if (!isFinishing() && !isDestroyed() && response.isSuccessful()) {
                                                Toast.makeText(DecideActivity.this, "Cảm ơn bạn đã đánh giá!", Toast.LENGTH_SHORT).show();
                                            }
                                        }

                                        @Override
                                        public void onFailure(@NonNull Call<com.example.dishcision.network.AuthResponse> call, @NonNull Throwable t) {}
                                    });
                        }
                    }
                });
            }
        }

        if (btnCloseAiDialog != null) btnCloseAiDialog.setOnClickListener(v -> dialog.dismiss());

        final List<String> aiSuggestedDishes = new ArrayList<>();
        LinearLayout[] itemCards = {cardAiItem1, cardAiItem2, cardAiItem3};
        TextView[] dishViews = {tvAiDish1, tvAiDish2, tvAiDish3};
        TextView[] restaurantViews = {tvAiRestaurant1, tvAiRestaurant2, tvAiRestaurant3};
        TextView[] addressViews = {tvAiAddress1, tvAiAddress2, tvAiAddress3};
        TextView[] reasonViews = {tvAiReason1, tvAiReason2, tvAiReason3};
        LinearLayout[] directionsButtons = {btnDirections1, btnDirections2, btnDirections3};

        if (btnCallGemini != null) {
            btnCallGemini.setOnClickListener(v -> {
                if (currentGpsLat == null || currentGpsLng == null) {
                    Toast.makeText(DecideActivity.this, "Vui lòng bật định vị GPS để nhận vị trí chính xác", Toast.LENGTH_SHORT).show();
                    requestLocationAccess();
                    return;
                }

                try {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.hideSoftInputFromWindow(dialogView.getWindowToken(), 0);
                } catch (Exception ignored) {}

                String foodPref = edtAiFoodPreference != null ? edtAiFoodPreference.getText().toString().trim() : "";
                String cravingText = edtAiCraving != null ? edtAiCraving.getText().toString().trim() : "";
                String promptText = !cravingText.isEmpty() ? cravingText : (!foodPref.isEmpty() ? foodPref : "Gợi ý quán và món ăn ngon hôm nay");
                if (pbAiLoading != null) pbAiLoading.setVisibility(View.VISIBLE);
                if (tvBtnCallGemini != null) tvBtnCallGemini.setText("Đang tìm quán và món ngon...");
                btnCallGemini.setEnabled(false);
                applyAiStarRating(aiStars, tvAiRatingLabel, ratingDescriptions, 0);

                FoodDecideRequest request = new FoodDecideRequest(
                        promptText,
                        "Bình dân",
                        1,
                        promptText,
                        foodPref,
                        currentGpsLat,
                        currentGpsLng,
                        selectedDistanceKm
                );

                ApiClient.getApiService().foodDecide(request).enqueue(new Callback<FoodDecideResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<FoodDecideResponse> call, @NonNull Response<FoodDecideResponse> response) {
                        btnCallGemini.setEnabled(true);
                        if (pbAiLoading != null) pbAiLoading.setVisibility(View.GONE);
                        if (tvBtnCallGemini != null) tvBtnCallGemini.setText("Tìm quán và món ngon");

                        if (isFinishing() || isDestroyed()) return;

                        aiSuggestedDishes.clear();
                        for (int i = 0; i < 3; i++) {
                            if (itemCards[i] != null) itemCards[i].setVisibility(View.GONE);
                        }

                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            lastAiRequestId[0] = response.body().getData().requestId;
                            List<FoodDecideResponse.Suggestion> list = response.body().getData().suggestions;
                            if (list != null) {
                                int shown = 0;
                                for (FoodDecideResponse.Suggestion s : list) {
                                    if (s != null && s.dishName != null && !s.dishName.trim().isEmpty() && shown < 3) {
                                        String cleanDish = s.dishName.trim();
                                        aiSuggestedDishes.add(cleanDish);

                                        if (dishViews[shown] != null) {
                                            StringBuilder dishSb = new StringBuilder();
                                            dishSb.append(shown + 1).append(". ").append(cleanDish);
                                            if (s.estimatedPrice != null && !s.estimatedPrice.trim().isEmpty()) {
                                                dishSb.append(" • ").append(s.estimatedPrice.trim());
                                            }
                                            dishViews[shown].setText(dishSb.toString());
                                        }

                                        if (restaurantViews[shown] != null) {
                                            StringBuilder restSb = new StringBuilder();
                                            if (s.restaurantName != null && !s.restaurantName.trim().isEmpty()) {
                                                restSb.append(s.restaurantName.trim());
                                            } else {
                                                restSb.append("Quán ăn gợi ý");
                                            }
                                            if (s.distanceKm != null && s.distanceKm > 0) {
                                                restSb.append(" • Cách ").append(String.format(java.util.Locale.US, "%.1f", s.distanceKm)).append(" km");
                                            }
                                            if (s.rating != null && s.rating > 0) {
                                                restSb.append(" • ").append(String.format(java.util.Locale.US, "%.1f", s.rating)).append(" sao");
                                            }
                                            if (s.reviewCount != null && s.reviewCount > 0) {
                                                restSb.append(" • ").append(s.reviewCount).append(" đánh giá");
                                            }
                                            restaurantViews[shown].setText(restSb.toString());
                                        }

                                        if (addressViews[shown] != null) {
                                            if (s.address != null && !s.address.trim().isEmpty()) {
                                                addressViews[shown].setText(s.address.trim());
                                                addressViews[shown].setVisibility(View.VISIBLE);
                                            } else {
                                                addressViews[shown].setVisibility(View.GONE);
                                            }
                                        }

                                        if (reasonViews[shown] != null) {
                                            StringBuilder reasonSb = new StringBuilder();
                                            if (s.reason != null && !s.reason.trim().isEmpty()) {
                                                reasonSb.append(s.reason.trim());
                                            }
                                            if (s.sampleReview != null && !s.sampleReview.trim().isEmpty()) {
                                                if (reasonSb.length() > 0) {
                                                    reasonSb.append("\n");
                                                }
                                                reasonSb.append("Đánh giá thực tế từ khách: \"").append(s.sampleReview.trim()).append("\"");
                                            }
                                            if (reasonSb.length() > 0) {
                                                reasonViews[shown].setText(reasonSb.toString());
                                                reasonViews[shown].setVisibility(View.VISIBLE);
                                            } else {
                                                reasonViews[shown].setVisibility(View.GONE);
                                            }
                                        }

                                        if (directionsButtons[shown] != null) {
                                            final String targetMapUrl = (s.mapsUrl != null && !s.mapsUrl.trim().isEmpty()) ? s.mapsUrl.trim() : null;
                                            final Double targetLat = s.lat;
                                            final Double targetLng = s.lng;
                                            final String fallbackName = s.restaurantName != null ? s.restaurantName : cleanDish;

                                            directionsButtons[shown].setOnClickListener(vDir -> {
                                                try {
                                                    Intent mapIntent;
                                                    if (targetMapUrl != null) {
                                                        mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(targetMapUrl));
                                                    } else if (targetLat != null && targetLng != null) {
                                                        String dirUrl = "https://www.google.com/maps/dir/?api=1&destination=" + targetLat + "," + targetLng + "&travelmode=driving";
                                                        mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(dirUrl));
                                                    } else {
                                                        String searchUrl = "https://www.google.com/maps/search/?api=1&query=" + Uri.encode(fallbackName);
                                                        mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl));
                                                    }
                                                    startActivity(mapIntent);
                                                } catch (Exception ex) {
                                                    Toast.makeText(DecideActivity.this, "Không thể mở ứng dụng bản đồ", Toast.LENGTH_SHORT).show();
                                                }
                                            });
                                        }

                                        if (itemCards[shown] != null) {
                                            itemCards[shown].setVisibility(View.VISIBLE);
                                        }
                                        shown++;
                                    }
                                }
                            }
                        }

                        if (aiSuggestedDishes.isEmpty()) {
                            if (containerAiResults != null) containerAiResults.setVisibility(View.GONE);
                            Toast.makeText(DecideActivity.this, "AI chưa trả về gợi ý phù hợp. Vui lòng thử lại!", Toast.LENGTH_SHORT).show();
                        } else {
                            if (containerAiResults != null) containerAiResults.setVisibility(View.VISIBLE);
                            Toast.makeText(DecideActivity.this, "Đã gợi ý " + aiSuggestedDishes.size() + " quán và món ngon!", Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<FoodDecideResponse> call, @NonNull Throwable t) {
                        btnCallGemini.setEnabled(true);
                        if (pbAiLoading != null) pbAiLoading.setVisibility(View.GONE);
                        if (tvBtnCallGemini != null) tvBtnCallGemini.setText("Tìm quán và món ngon");
                        if (!isFinishing() && !isDestroyed()) {
                            if (containerAiResults != null) containerAiResults.setVisibility(View.GONE);
                            Toast.makeText(DecideActivity.this, "Không thể kết nối dịch vụ gợi ý AI.", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            });
        }

        if (btnApplyAiToWheel != null) {
            btnApplyAiToWheel.setOnClickListener(v -> {
                if (aiSuggestedDishes.size() >= 2) {
                    currentDishes.clear();
                    currentDishes.addAll(aiSuggestedDishes);
                    updateUI();
                    dialog.dismiss();
                    Toast.makeText(DecideActivity.this, "Đã đưa " + aiSuggestedDishes.size() + " món vào vòng quay!", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(DecideActivity.this, "Cần ít nhất 2 món được gợi ý để quay!", Toast.LENGTH_SHORT).show();
                }
            });
        }

        dialog.show();
    }

    private void applyAiStarRating(ImageView[] aiStars, TextView tvAiRatingLabel, String[] ratingDescriptions, int rating) {
        for (int i = 0; i < aiStars.length; i++) {
            ImageView star = aiStars[i];
            if (star == null) continue;
            boolean filled = i < rating;
            star.setImageResource(filled ? R.drawable.ic_star : R.drawable.ic_star_outline);
            star.setColorFilter(filled ? 0xFFFFB300 : 0xFF9E9E9E);
        }
        if (tvAiRatingLabel != null) {
            if (rating >= 1 && rating <= 5) {
                tvAiRatingLabel.setText(ratingDescriptions[rating - 1]);
                tvAiRatingLabel.setTextColor(ContextCompat.getColor(this, R.color.primary));
            } else {
                tvAiRatingLabel.setText("Chạm vào sao để đánh giá");
                tvAiRatingLabel.setTextColor(ContextCompat.getColor(this, R.color.text_gray));
            }
        }
    }

    private List<String> parseDishesFromText(String rawText) {
        List<String> list = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) return list;

        if (rawText.contains("\n")) {
            String[] lines = rawText.split("\\r?\\n");
            for (String line : lines) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) list.add(trimmed);
            }
        } else if (rawText.contains(",")) {
            String[] parts = rawText.split(",");
            for (String part : parts) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) list.add(trimmed);
            }
        } else {
            String trimmed = rawText.trim();
            if (!trimmed.isEmpty()) list.add(trimmed);
        }
        return list;
    }

    private void applyTypedDishes() {
        if (edtDishList == null) return;
        String rawText = edtDishList.getText().toString();
        List<String> validDishes = parseDishesFromText(rawText);

        if (validDishes.size() < 2) {
            Toast.makeText(this, "Vui lòng nhập ít nhất 2 món ăn trên vòng quay!", Toast.LENGTH_SHORT).show();
            return;
        }

        if (validDishes.size() > 15) {
            Toast.makeText(this, "Bạn đã đạt giới hạn vòng quay", Toast.LENGTH_SHORT).show();
            return;
        }

        currentDishes.clear();
        currentDishes.addAll(validDishes);

        int count = currentDishes.size();
        if (tvItemCountDisplay != null) tvItemCountDisplay.setText(count + " món");
        if (tvDishCountBadge != null) tvDishCountBadge.setText(count + " món đã nhập");

        if (wheelView != null) {
            wheelView.setItems(currentDishes);
            wheelView.setRotation(0f);
        }

        updateChipStyles(count);

        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && getCurrentFocus() != null) {
                imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
            }
        } catch (Exception ignored) {}

        Toast.makeText(this, "Đã cập nhật vòng quay với " + count + " món ăn!", Toast.LENGTH_SHORT).show();
    }

    private void performSpinWheel() {
        if (edtDishList != null) {
            List<String> typedList = parseDishesFromText(edtDishList.getText().toString());
            if (typedList.size() >= 2 && !typedList.equals(currentDishes)) {
                if (typedList.size() > 15) {
                    Toast.makeText(this, "Bạn đã đạt giới hạn vòng quay", Toast.LENGTH_SHORT).show();
                    return;
                }
                currentDishes.clear();
                currentDishes.addAll(typedList);
                if (wheelView != null) wheelView.setItems(currentDishes);
                int count = currentDishes.size();
                if (tvItemCountDisplay != null) tvItemCountDisplay.setText(count + " món");
                if (tvDishCountBadge != null) tvDishCountBadge.setText(count + " món đã nhập");
                updateChipStyles(count);
            }
        }

        if (currentDishes.size() < 2) {
            Toast.makeText(this, "Vui lòng có ít nhất 2 món trên vòng quay!", Toast.LENGTH_SHORT).show();
            return;
        }

        btnSpinCenter.setEnabled(false);

        int count = currentDishes.size();
        int winningIndex = random.nextInt(count);
        final String winningDish = currentDishes.get(winningIndex);

        float sweepAngle = 360f / count;
        float midAngle = winningIndex * sweepAngle + (sweepAngle / 2f);
        float targetOffset = (270f - midAngle + 360f) % 360f;
        float jitter = (random.nextFloat() * 2f - 1f) * (sweepAngle * 0.25f);
        float finalTargetAngleMod = (targetOffset + jitter + 360f) % 360f;

        float currentRot = wheelView != null ? wheelView.getRotation() : 0f;
        float currentMod = (currentRot % 360f + 360f) % 360f;
        float delta = finalTargetAngleMod - currentMod;
        if (delta < 0) delta += 360f;

        int fullSpins = 5 + random.nextInt(2);
        float targetRotation = currentRot + (fullSpins * 360f) + delta;

        if (wheelView != null) {
            wheelView.animate()
                    .rotation(targetRotation)
                    .setDuration(2600)
                    .setInterpolator(new DecelerateInterpolator(1.8f))
                    .withEndAction(() -> {
                        btnSpinCenter.setEnabled(true);
                        wheelView.postDelayed(() -> navigateToResult(winningDish), 450);
                    })
                    .start();
        } else {
            btnSpinCenter.setEnabled(true);
            navigateToResult(winningDish);
        }
    }

    private void navigateToResult(String dishName) {
        Intent intent = new Intent(DecideActivity.this, TodayRestaurantResultActivity.class);
        intent.putExtra(TodayRestaurantResultActivity.EXTRA_DISH_NAME, dishName);
        startActivity(intent);
    }
}
