package com.example.dishcision;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.dishcision.network.ApiClient;
import com.example.dishcision.network.AuthHelper;
import com.example.dishcision.network.AuthResponse;
import com.example.dishcision.network.CurrentUserBinder;
import com.example.dishcision.network.FeedPostsResponse;
import com.example.dishcision.network.ImageLoader;
import com.example.dishcision.network.ReviewsResponse;
import com.example.dishcision.network.StoreDetailResponse;
import com.example.dishcision.network.TokenManager;
import com.example.dishcision.network.UserProfileResponse;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class UserProfileActivity extends AppCompatActivity {

    private ImageView btnBack;
    private ImageView btnShare;
    private ImageView btnMore;
    private ImageView imgHeaderSelfAvatar;
    private ImageView imgAvatar;
    private ImageView imgVerifiedBadge;

    private LinearLayout colPosts;
    private LinearLayout colFollowers;
    private LinearLayout colFollowing;
    private TextView tvPostsCount;
    private TextView tvFollowersCount;
    private TextView tvFollowingCount;

    private TextView tvFullName;
    private TextView tvHandle;
    private LinearLayout layoutBadgesRow;
    private TextView tvRoleBadge;
    private TextView tvLocationBadge;
    private TextView tvRatingBadge;
    private TextView tvBio;

    private LinearLayout btnFollow;
    private ImageView imgFollowIcon;
    private TextView tvFollowText;
    private LinearLayout btnMessage;

    private LinearLayout gridUserPostsContainer;
    private TextView tvEmptyUserPosts;
    private View tabPosts;
    private View tabReviews;
    private LinearLayout containerUserReviews;
    private TextView tvEmptyUserReviews;
    private int postsEmptyVisibility = View.GONE;
    private boolean reviewsLoaded = false;

    private TokenManager tokenManager;
    private int targetUserId = 0;
    private String displayName = "";
    private String handleText = "";
    private int followersCount = 0;
    private int followingCount = 0;
    private boolean isFollowing = false;
    private boolean isFollowInFlight = false;
    private boolean skipFirstResumeFetch = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        targetUserId = getIntent().getIntExtra("USER_ID", 0);
        if (targetUserId <= 0) {
            String raw = getIntent().getStringExtra("USER_ID");
            if (raw != null && !raw.trim().isEmpty()) {
                try {
                    targetUserId = Integer.parseInt(raw.trim());
                } catch (Exception ignored) {}
            }
        }

        if (targetUserId <= 0) {
            Toast.makeText(this, "Không tìm thấy thông tin người dùng", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        int selfId = AuthHelper.getCurrentUserId(this);
        if (selfId > 0 && targetUserId == selfId) {
            startActivity(new Intent(this, ProfileActivity.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_user_profile);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        tokenManager = new TokenManager(this);

        initViews();
        setupListeners();
        CurrentUserBinder.bind(this, imgHeaderSelfAvatar, null, null);
        fetchUserProfileApi();
        fetchUserPostsApi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipFirstResumeFetch) {
            skipFirstResumeFetch = false;
            return;
        }
        fetchUserProfileApi();
        fetchUserPostsApi();
    }

    private void initViews() {
        btnBack = findViewById(R.id.btnBack);
        btnShare = findViewById(R.id.btnShare);
        btnMore = findViewById(R.id.btnMore);
        imgHeaderSelfAvatar = findViewById(R.id.imgHeaderSelfAvatar);
        imgAvatar = findViewById(R.id.imgAvatar);
        imgVerifiedBadge = findViewById(R.id.imgVerifiedBadge);

        colPosts = findViewById(R.id.colPosts);
        colFollowers = findViewById(R.id.colFollowers);
        colFollowing = findViewById(R.id.colFollowing);
        tvPostsCount = findViewById(R.id.tvPostsCount);
        tvFollowersCount = findViewById(R.id.tvFollowersCount);
        tvFollowingCount = findViewById(R.id.tvFollowingCount);

        tvFullName = findViewById(R.id.tvFullName);
        tvHandle = findViewById(R.id.tvHandle);
        layoutBadgesRow = findViewById(R.id.layoutBadgesRow);
        tvRoleBadge = findViewById(R.id.tvRoleBadge);
        tvLocationBadge = findViewById(R.id.tvLocationBadge);
        tvRatingBadge = findViewById(R.id.tvRatingBadge);
        tvBio = findViewById(R.id.tvBio);

        btnFollow = findViewById(R.id.btnFollow);
        imgFollowIcon = findViewById(R.id.imgFollowIcon);
        tvFollowText = findViewById(R.id.tvFollowText);
        btnMessage = findViewById(R.id.btnMessage);

        gridUserPostsContainer = findViewById(R.id.gridUserPostsContainer);
        tvEmptyUserPosts = findViewById(R.id.tvEmptyUserPosts);
        tabPosts = findViewById(R.id.tabPosts);
        tabReviews = findViewById(R.id.tabReviews);
        containerUserReviews = findViewById(R.id.containerUserReviews);
        tvEmptyUserReviews = findViewById(R.id.tvEmptyUserReviews);
        setTabActive(tabPosts, true);
        setTabActive(tabReviews, false);
        if (tabPosts != null) tabPosts.setOnClickListener(v -> showTab(false));
        if (tabReviews != null) tabReviews.setOnClickListener(v -> showTab(true));
        if (tvRatingBadge != null) tvRatingBadge.setOnClickListener(v -> showTab(true));
    }

    private void setTabActive(View tab, boolean active) {
        if (!(tab instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup t = (android.view.ViewGroup) tab;
        android.view.ViewGroup row = (android.view.ViewGroup) t.getChildAt(0);
        ImageView icon = (ImageView) row.getChildAt(0);
        TextView label = (TextView) row.getChildAt(1);
        int color = active ? 0xFFFF5A36 : 0xFF6B7280;
        icon.setColorFilter(color);
        label.setTextColor(color);
        label.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        View bar = t.getChildAt(1);
        bar.setBackgroundColor(active ? 0xFFFF5A36 : 0xFFE9EBF4);
        bar.getLayoutParams().height = (int) (getResources().getDisplayMetrics().density * (active ? 2 : 1));
        bar.requestLayout();
    }

    private void showTab(boolean reviews) {
        if (gridUserPostsContainer == null || containerUserReviews == null) return;
        if (reviews && gridUserPostsContainer.getVisibility() == View.VISIBLE) {
            postsEmptyVisibility = tvEmptyUserPosts.getVisibility();
        }
        setTabActive(tabPosts, !reviews);
        setTabActive(tabReviews, reviews);
        gridUserPostsContainer.setVisibility(reviews ? View.GONE : View.VISIBLE);
        tvEmptyUserPosts.setVisibility(reviews ? View.GONE : postsEmptyVisibility);
        containerUserReviews.setVisibility(reviews ? View.VISIBLE : View.GONE);
        if (!reviews) tvEmptyUserReviews.setVisibility(View.GONE);
        if (reviews && !reviewsLoaded) loadStoreReviews();
        else if (reviews) tvEmptyUserReviews.setVisibility(containerUserReviews.getChildCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void loadRatingBadge() {
        ApiClient.getApiService().getStoreDetail(ApiClient.getAuthHeader(this), targetUserId)
                .enqueue(new Callback<StoreDetailResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<StoreDetailResponse> call, @NonNull Response<StoreDetailResponse> response) {
                        if (isFinishing() || isDestroyed() || tvRatingBadge == null) return;
                        if (response.isSuccessful() && response.body() != null && response.body().data != null) {
                            bindStoreInfo(response.body().data);
                        }
                        if (!response.isSuccessful() || response.body() == null || response.body().data == null
                                || response.body().data.reviews == null || response.body().data.reviews.isEmpty()) return;
                        // tính từ các đánh giá thật, không dùng số lưu sẵn của server (có thể chưa cập nhật)
                        double sum = 0;
                        for (ReviewsResponse.ReviewItem r : response.body().data.reviews) sum += r.rating;
                        tvRatingBadge.setText(String.format(java.util.Locale.US, "%.1f ⭐", sum / response.body().data.reviews.size()));
                        tvRatingBadge.setVisibility(View.VISIBLE);
                    }

                    @Override
                    public void onFailure(@NonNull Call<StoreDetailResponse> call, @NonNull Throwable t) { }
                });
    }

    private void bindStoreInfo(StoreDetailResponse.StoreDetailData s) {
        View card = findViewById(R.id.layoutStoreInfo);
        TextView info = findViewById(R.id.tvStoreInfo);
        if (card == null || info == null) return;
        StringBuilder sb = new StringBuilder();
        if (s.address != null && !s.address.trim().isEmpty()) sb.append("📍 ").append(s.address.trim());
        String hours = s.openHours != null ? s.openHours.trim() : "";
        if (sb.length() > 0) sb.append("\n");
        sb.append("⏱ ").append(s.isOpen ? "Đang mở cửa" : "Đã đóng cửa");
        if (!hours.isEmpty()) sb.append(" · ").append(hours);
        if (s.highlightDish != null && !s.highlightDish.trim().isEmpty()) {
            sb.append("\n♨ Món nổi bật: ").append(s.highlightDish.trim());
            if (s.dishPrice != null && !s.dishPrice.isEmpty()) sb.append(" – ").append(s.dishPrice);
        }
        info.setText(sb.toString());
        card.setVisibility(View.VISIBLE);
        View btn = findViewById(R.id.btnOpenStoreDetail);
        if (btn != null) {
            btn.setOnClickListener(v -> {
                Intent i = new Intent(this, StoreDetailActivity.class);
                i.putExtra("STORE_ID", targetUserId);
                startActivity(i);
            });
        }
    }

    private void loadStoreReviews() {
        ApiClient.getApiService().getStoreDetail(ApiClient.getAuthHeader(this), targetUserId)
                .enqueue(new Callback<StoreDetailResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<StoreDetailResponse> call, @NonNull Response<StoreDetailResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (!response.isSuccessful() || response.body() == null || response.body().data == null) {
                            tvEmptyUserReviews.setVisibility(View.VISIBLE);
                            return;
                        }
                        reviewsLoaded = true;
                        containerUserReviews.removeAllViews();
                        List<ReviewsResponse.ReviewItem> list = response.body().data.reviews;
                        if (list != null) {
                            for (ReviewsResponse.ReviewItem r : list) {
                                if (r != null) containerUserReviews.addView(ReviewCardHelper.build(UserProfileActivity.this, r));
                            }
                        }
                        tvEmptyUserReviews.setVisibility(containerUserReviews.getChildCount() == 0 ? View.VISIBLE : View.GONE);
                    }

                    @Override
                    public void onFailure(@NonNull Call<StoreDetailResponse> call, @NonNull Throwable t) {
                        if (isFinishing() || isDestroyed()) return;
                        tvEmptyUserReviews.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void setupListeners() {
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }

        if (imgHeaderSelfAvatar != null) {
            imgHeaderSelfAvatar.setOnClickListener(v -> startActivity(new Intent(UserProfileActivity.this, ProfileActivity.class)));
        }

        if (btnShare != null) {
            btnShare.setOnClickListener(v -> {
                String name = !displayName.isEmpty() ? displayName : (!handleText.isEmpty() ? handleText : "Thành viên Dishcision");
                String profileUrl = ApiClient.getServerRootUrl() + "/users/" + targetUserId;
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("text/plain");
                shareIntent.putExtra(Intent.EXTRA_SUBJECT, "Hồ sơ Dishcision");
                shareIntent.putExtra(Intent.EXTRA_TEXT, "Xem trang cá nhân của " + name + " trên Dishcision:\n" + profileUrl);
                startActivity(Intent.createChooser(shareIntent, "Chia sẻ trang cá nhân"));
            });
        }

        if (btnMore != null) {
            btnMore.setOnClickListener(v -> {
                PopupMenu popupMenu = new PopupMenu(UserProfileActivity.this, btnMore);
                popupMenu.getMenu().add(0, 1, 0, "Sao chép liên kết hồ sơ");
                popupMenu.getMenu().add(0, 2, 1, "Báo cáo người dùng");
                popupMenu.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) {
                        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Profile Link", ApiClient.getServerRootUrl() + "/users/" + targetUserId));
                        }
                        Toast.makeText(UserProfileActivity.this, "Đã sao chép liên kết hồ sơ", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                    if (item.getItemId() == 2) {
                        Intent intent = new Intent(UserProfileActivity.this, ReportContentActivity.class);
                        intent.putExtra("REPORTED_USER_ID", targetUserId);
                        if (tvFullName != null && tvFullName.getText() != null) {
                            intent.putExtra("TARGET_TITLE", tvFullName.getText().toString());
                        }
                        if (tvHandle != null && tvHandle.getText() != null) {
                            intent.putExtra("TARGET_SUBTITLE", tvHandle.getText().toString());
                        }
                        startActivity(intent);
                        return true;
                    }
                    return false;
                });
                popupMenu.show();
            });
        }

        if (colPosts != null) {
            colPosts.setOnClickListener(v -> openUserPosts(0, 1));
        }

        if (colFollowers != null) {
            colFollowers.setOnClickListener(v -> openFollowersScreen("followers"));
        }

        if (colFollowing != null) {
            colFollowing.setOnClickListener(v -> openFollowersScreen("following"));
        }

        if (btnFollow != null) {
            btnFollow.setOnClickListener(v -> toggleFollow());
        }

        if (btnMessage != null) {
            btnMessage.setOnClickListener(v -> {
                Intent intent = new Intent(UserProfileActivity.this, ChatActivity.class);
                intent.putExtra("USER_ID", targetUserId);
                intent.putExtra("CHAT_NAME", !displayName.isEmpty() ? displayName : handleText);
                startActivity(intent);
            });
        }

        BottomNavHelper.bind(this, BottomNavHelper.TAB_NONE);
    }

    private void openFollowersScreen(String activeTab) {
        Intent intent = new Intent(UserProfileActivity.this, FollowersActivity.class);
        intent.putExtra("USER_ID", String.valueOf(targetUserId));
        intent.putExtra("DISPLAY_NAME", displayName);
        intent.putExtra("USERNAME", handleText);
        intent.putExtra("FOLLOWERS_COUNT", PostFeedHelper.formatCount(followersCount));
        intent.putExtra("FOLLOWING_COUNT", PostFeedHelper.formatCount(followingCount));
        intent.putExtra("ACTIVE_TAB", activeTab);
        startActivity(intent);
    }

    private void openUserPosts(int postId, int position) {
        Intent intent = new Intent(UserProfileActivity.this, MyPostsActivity.class);
        intent.putExtra(MyPostsActivity.EXTRA_USER_ID, targetUserId);
        intent.putExtra(MyPostsActivity.EXTRA_USER_NAME, !displayName.isEmpty() ? displayName : handleText);
        if (postId > 0) intent.putExtra(MyPostsActivity.EXTRA_POST_ID, postId);
        intent.putExtra(MyPostsActivity.EXTRA_POST_INDEX, position);
        startActivity(intent);
    }

    private void fetchUserProfileApi() {
        String authHeader = ApiClient.getAuthHeader(this);
        ApiClient.getApiService().getUserProfile(authHeader, String.valueOf(targetUserId))
                .enqueue(new Callback<UserProfileResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<UserProfileResponse> call, @NonNull Response<UserProfileResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            bindUserData(response.body().getData());
                        } else if (response.code() == 404) {
                            Toast.makeText(UserProfileActivity.this, "Người dùng không tồn tại", Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<UserProfileResponse> call, @NonNull Throwable t) {
                        if (!isFinishing() && !isDestroyed() && displayName.isEmpty()) {
                            Toast.makeText(UserProfileActivity.this, "Không thể tải thông tin người dùng", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void bindUserData(UserProfileResponse.UserData user) {
        String rawUsername = user.username != null ? user.username.replace("@", "").trim() : "";
        displayName = user.fullName != null && !user.fullName.trim().isEmpty() ? user.fullName.trim() : rawUsername;
        handleText = rawUsername.isEmpty() ? "" : "@" + rawUsername;

        if (tvFullName != null) tvFullName.setText(displayName);
        if (tvHandle != null) tvHandle.setText(handleText);

        followersCount = Math.max(0, user.followersCount);
        followingCount = Math.max(0, user.followingCount);
        if (tvPostsCount != null) tvPostsCount.setText(PostFeedHelper.formatCount(user.postsCount));
        if (tvFollowersCount != null) tvFollowersCount.setText(PostFeedHelper.formatCount(followersCount));
        if (tvFollowingCount != null) tvFollowingCount.setText(PostFeedHelper.formatCount(followingCount));

        if (tvBio != null) {
            if (user.profileRestricted) {
                tvBio.setText("Thông tin cá nhân đang ở chế độ riêng tư.");
            } else {
                String bio = user.bio != null ? user.bio.trim() : "";
                tvBio.setText(bio.isEmpty() ? "Chưa có tiểu sử giới thiệu." : bio);
            }
        }

        if (imgAvatar != null) {
            ImageLoader.loadAvatar(imgAvatar, user.avatarUrl);
        }

        boolean isRestaurant = "RestaurantAccount".equals(user.role);
        boolean isAdmin = "Admin".equals(user.role);
        if (tabReviews != null) tabReviews.setVisibility(isRestaurant ? View.VISIBLE : View.GONE);
        if (imgVerifiedBadge != null) {
            imgVerifiedBadge.setVisibility(user.isVerified || isAdmin ? View.VISIBLE : View.GONE);
        }

        if (isRestaurant) loadRatingBadge();
        else if (tvRatingBadge != null) tvRatingBadge.setVisibility(View.GONE);

        boolean showRole = isRestaurant || isAdmin;
        if (tvRoleBadge != null) {
            if (isRestaurant) {
                tvRoleBadge.setText("🏪 Đối tác Nhà hàng");
                tvRoleBadge.setVisibility(View.VISIBLE);
            } else if (isAdmin) {
                tvRoleBadge.setText("🛡️ Quản trị viên");
                tvRoleBadge.setVisibility(View.VISIBLE);
            } else {
                tvRoleBadge.setVisibility(View.GONE);
            }
        }

        boolean showCity = !user.profileRestricted && user.city != null && !user.city.trim().isEmpty();
        boolean showPref = !user.profileRestricted && user.preferences != null && !user.preferences.isEmpty();
        if (tvLocationBadge != null) {
            if (showCity) {
                tvLocationBadge.setText("" + user.city.trim());
                tvLocationBadge.setVisibility(View.VISIBLE);
            } else if (showPref) {
                tvLocationBadge.setText("#" + user.preferences.get(0).replace("#", "").trim());
                tvLocationBadge.setVisibility(View.VISIBLE);
            } else {
                tvLocationBadge.setVisibility(View.GONE);
            }
        }

        if (layoutBadgesRow != null) {
            layoutBadgesRow.setVisibility(showRole || showCity || showPref ? View.VISIBLE : View.GONE);
        }

        isFollowing = user.isFollowing;
        updateFollowButtonUi();
    }

    private void updateFollowButtonUi() {
        if (btnFollow == null) return;
        if (isFollowing) {
            btnFollow.setBackgroundResource(R.drawable.bg_button_light_blue);
            if (imgFollowIcon != null) imgFollowIcon.setVisibility(View.GONE);
            if (tvFollowText != null) {
                tvFollowText.setText("✓ Đang theo dõi");
                tvFollowText.setTextColor(Color.parseColor("#141B2B"));
            }
        } else {
            btnFollow.setBackgroundResource(R.drawable.bg_button_orange);
            if (imgFollowIcon != null) imgFollowIcon.setVisibility(View.VISIBLE);
            if (tvFollowText != null) {
                tvFollowText.setText("+ Theo dõi");
                tvFollowText.setTextColor(Color.WHITE);
            }
        }
    }

    private void toggleFollow() {
        if (isFollowInFlight) return;
        if (!tokenManager.isLoggedIn()) {
            Toast.makeText(this, "Vui lòng đăng nhập lại để theo dõi", Toast.LENGTH_SHORT).show();
            return;
        }
        String auth = ApiClient.getAuthHeader(this);
        if (auth.isEmpty()) return;

        boolean targetState = !isFollowing;
        isFollowing = targetState;
        followersCount = Math.max(0, followersCount + (targetState ? 1 : -1));
        updateFollowButtonUi();
        if (tvFollowersCount != null) tvFollowersCount.setText(PostFeedHelper.formatCount(followersCount));
        isFollowInFlight = true;

        Call<AuthResponse> call = targetState
                ? ApiClient.getApiService().followUser(auth, String.valueOf(targetUserId))
                : ApiClient.getApiService().unfollowUser(auth, String.valueOf(targetUserId));

        call.enqueue(new Callback<AuthResponse>() {
            @Override
            public void onResponse(@NonNull Call<AuthResponse> call, @NonNull Response<AuthResponse> response) {
                isFollowInFlight = false;
                if (isFinishing() || isDestroyed()) return;
                if (response.isSuccessful()) {
                    Toast.makeText(UserProfileActivity.this, targetState ? "Đã theo dõi" : "Đã hủy theo dõi", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (targetState && response.code() == 409) {
                    isFollowing = true;
                    updateFollowButtonUi();
                    return;
                }
                isFollowing = !targetState;
                followersCount = Math.max(0, followersCount + (targetState ? -1 : 1));
                updateFollowButtonUi();
                if (tvFollowersCount != null) tvFollowersCount.setText(PostFeedHelper.formatCount(followersCount));
                Toast.makeText(UserProfileActivity.this, "Không thể cập nhật trạng thái theo dõi", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onFailure(@NonNull Call<AuthResponse> call, @NonNull Throwable t) {
                isFollowInFlight = false;
                if (isFinishing() || isDestroyed()) return;
                isFollowing = !targetState;
                followersCount = Math.max(0, followersCount + (targetState ? -1 : 1));
                updateFollowButtonUi();
                if (tvFollowersCount != null) tvFollowersCount.setText(PostFeedHelper.formatCount(followersCount));
                Toast.makeText(UserProfileActivity.this, "Lỗi kết nối máy chủ", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void fetchUserPostsApi() {
        String authHeader = ApiClient.getAuthHeader(this);
        ApiClient.getApiService().getUserPosts(authHeader, String.valueOf(targetUserId))
                .enqueue(new Callback<FeedPostsResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<FeedPostsResponse> call, @NonNull Response<FeedPostsResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            List<FeedPostsResponse.PostItem> posts = response.body().getData();
                            PostFeedHelper.renderPostGrid(
                                    UserProfileActivity.this,
                                    gridUserPostsContainer,
                                    tvEmptyUserPosts,
                                    posts,
                                    "Người dùng chưa có bài viết nào",
                                    (post, pos) -> openUserPosts(post.postId, pos + 1)
                            );
                        } else if (response.code() == 403) {
                            PostFeedHelper.renderPostGrid(
                                    UserProfileActivity.this,
                                    gridUserPostsContainer,
                                    tvEmptyUserPosts,
                                    null,
                                    "Bài viết đang ở chế độ riêng tư",
                                    null
                            );
                        } else if (gridUserPostsContainer != null && gridUserPostsContainer.getChildCount() == 0) {
                            PostFeedHelper.renderPostGrid(UserProfileActivity.this, gridUserPostsContainer, tvEmptyUserPosts, null, "Người dùng chưa có bài viết nào", null);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<FeedPostsResponse> call, @NonNull Throwable t) {
                        if (isFinishing() || isDestroyed()) return;
                        if (gridUserPostsContainer != null && gridUserPostsContainer.getChildCount() == 0) {
                            PostFeedHelper.renderPostGrid(UserProfileActivity.this, gridUserPostsContainer, tvEmptyUserPosts, null, "Người dùng chưa có bài viết nào", null);
                        }
                    }
                });
    }
}
