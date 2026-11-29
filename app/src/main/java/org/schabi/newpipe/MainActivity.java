/*
 * Created by Christian Schabesberger on 02.08.16.
 * <p>
 * Copyright (C) Christian Schabesberger 2016 <chris.schabesberger@mailbox.org>
 * DownloadActivity.java is part of NewPipe.
 * <p>
 * NewPipe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * NewPipe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with NewPipe.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.schabi.newpipe;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentContainerView;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import org.schabi.newpipe.databinding.ActivityMainBinding;
import org.schabi.newpipe.databinding.ToolbarLayoutBinding;
import org.schabi.newpipe.error.ErrorUtil;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.comments.CommentsInfoItem;
import org.schabi.newpipe.fragments.BackPressable;
import org.schabi.newpipe.fragments.MainFragment;
import org.schabi.newpipe.fragments.detail.VideoDetailFragment;
import org.schabi.newpipe.fragments.list.comments.CommentRepliesFragment;
import org.schabi.newpipe.fragments.list.search.SearchFragment;
import org.schabi.newpipe.fragments.shorts.ShortsFragment;
import org.schabi.newpipe.local.feed.notifications.NotificationWorker;
import org.schabi.newpipe.local.history.StatisticsPlaylistFragment;
import org.schabi.newpipe.player.Player;
import org.schabi.newpipe.player.event.OnKeyDownListener;
import org.schabi.newpipe.player.helper.PlayerHolder;
import org.schabi.newpipe.player.playqueue.PlayQueue;
import org.schabi.newpipe.player.ui.MiniPlayerDismissal;
import org.schabi.newpipe.settings.UpdateSettingsFragment;
import org.schabi.newpipe.settings.migration.MigrationManager;
import org.schabi.newpipe.util.Constants;
import org.schabi.newpipe.util.DeviceUtils;
import org.schabi.newpipe.util.Localization;
import org.schabi.newpipe.util.MainNavigationHelper;
import org.schabi.newpipe.util.NavigationHelper;
import org.schabi.newpipe.util.PermissionHelper;
import org.schabi.newpipe.util.ReleaseVersionUtil;
import org.schabi.newpipe.util.SerializedCache;
import org.schabi.newpipe.util.ServiceHelper;
import org.schabi.newpipe.util.StateSaver;
import org.schabi.newpipe.util.ThemeHelper;
import org.schabi.newpipe.util.external_communication.ShareUtils;
import org.schabi.newpipe.views.FocusOverlayView;
import us.shandian.giga.service.DownloadManagerService;
import us.shandian.giga.ui.fragment.MissionsFragment;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    @SuppressWarnings("ConstantConditions")
    public static final boolean DEBUG = !BuildConfig.BUILD_TYPE.equals("release");

    private ActivityMainBinding mainBinding;
    private ToolbarLayoutBinding toolbarLayoutBinding;

    private BroadcastReceiver broadcastReceiver;

    public static final String KEY_IS_IN_BACKGROUND = "is_in_background";
    public static final String EXTRA_MAIN_NAVIGATION_DESTINATION =
            "org.schabi.newpipe.main_navigation_destination";

    private SharedPreferences sharedPreferences;
    private SharedPreferences.Editor sharedPrefEditor;
    private boolean changingMainNavigation;
    private boolean homeChromeHidden;
    /*//////////////////////////////////////////////////////////////////////////
    // Activity's LifeCycle
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        if (DEBUG) {
            Log.d(TAG, "onCreate() called with: "
                    + "savedInstanceState = [" + savedInstanceState + "]");
        }

        Localization.migrateAppLanguageSettingIfNecessary(getApplicationContext());
        ThemeHelper.setDayNightMode(this);
        ThemeHelper.setTheme(this, ServiceHelper.getSelectedServiceId(this));

        super.onCreate(savedInstanceState);
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        sharedPrefEditor = sharedPreferences.edit();

        mainBinding = ActivityMainBinding.inflate(getLayoutInflater());
        toolbarLayoutBinding = mainBinding.toolbarLayout;
        setContentView(mainBinding.getRoot());
        if (savedInstanceState == null) {
            // Fullscreen recreates the activity; don't re-check/re-prompt on every recreation.
            YmnUpdateManager.check(this);
        }
        initializeWebViewAfterFirstDraw();
        setupPlayerSheetChrome();

        setupMainNavigation();
        getSupportFragmentManager().addOnBackStackChangedListener(
                this::updateMainNavigationSelection);
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentResumed(@NonNull final FragmentManager fm,
                                                  @NonNull final Fragment fragment) {
                        super.onFragmentResumed(fm, fragment);
                        if (miniMode && fragment.getId() == R.id.fragment_holder) {
                            // FragmentContainerView may be reordered while a page is attached.
                            // Re-apply z-order after its view has completed the navigation transition.
                            mainBinding.getRoot().post(MainActivity.this::keepMiniPlayerOverlayOnTop);
                        }
                    }
                }, false);
        if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
            if (getIntent() != null
                    && getIntent().hasExtra(EXTRA_MAIN_NAVIGATION_DESTINATION)) {
                navigateToMainDestination(getIntent().getIntExtra(
                        EXTRA_MAIN_NAVIGATION_DESTINATION, R.id.main_navigation_home));
            } else if (isLauncherStartWithoutInternet()) {
                // Open the local downloads page when the app is launched without internet.
                if (!openDownloadsPage()) {
                    initFragments();
                }
            } else {
                initFragments();
            }
        }

        setSupportActionBar(toolbarLayoutBinding.toolbar);
        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayShowTitleEnabled(false);
        }
        if (DeviceUtils.isTv(this)) {
            FocusOverlayView.setupFocusObserver(this);
        }
        openMiniPlayerUponPlayerStarted();

        if (PermissionHelper.checkPostNotificationsPermission(this,
                PermissionHelper.POST_NOTIFICATIONS_REQUEST_CODE)) {
            // Schedule worker for checking for new streams and creating corresponding notifications
            // if this is enabled by the user.
            NotificationWorker.initialize(this);
        }
        if (!UpdateSettingsFragment.wasUserAskedForConsent(this)
                && !App.getInstance().isFirstRun()
                && ReleaseVersionUtil.INSTANCE.isReleaseApk()) {
            UpdateSettingsFragment.askForConsentToUpdateChecks(this);
        }

        // ReleaseVersionUtil.INSTANCE.isReleaseApk() will be true only for main official build
        // We want every release build (nightly, nightly-refactor) to show the popup
        if (!DEBUG) {
            showKeepAndroidDialog();
            showApi23RequirementDialog();
        }

        MigrationManager.showUserInfoIfPresent(this);
    }

    private boolean isLauncherStartWithoutInternet() {
        final Intent launchIntent = getIntent();
        if (launchIntent == null
                || !Intent.ACTION_MAIN.equals(launchIntent.getAction())
                || !launchIntent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            return false;
        }

        final ConnectivityManager connectivityManager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) {
            return true;
        }

        final Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) {
            return true;
        }

        final NetworkCapabilities capabilities =
                connectivityManager.getNetworkCapabilities(activeNetwork);
        return capabilities == null
                || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void initializeWebViewAfterFirstDraw() {
        final View decorView = getWindow().getDecorView();
        final ViewTreeObserver observer = decorView.getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (observer.isAlive()) {
                    observer.removeOnPreDrawListener(this);
                }
                decorView.post(() -> {
                    if (isFinishing() || isDestroyed() || !DeviceUtils.supportsWebView()) {
                        return;
                    }

                    // Initializes WebView's text rendering before any WebView-backed page is used,
                    // but only after the first frame so it does not hold the launch splash.
                    try {
                        new WebView(MainActivity.this);
                    } catch (final Throwable e) {
                        if (DEBUG) {
                            Log.e(TAG, "Failed to create WebView", e);
                        }
                    }
                });
                return true;
            }
        });
    }

    @Override
    protected void onPostCreate(final Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);

        final App app = App.getInstance();

        if (sharedPreferences.getBoolean(app.getString(R.string.update_app_key), false)
                && sharedPreferences
                .getBoolean(app.getString(R.string.update_check_consent_key), false)) {
            // Start the worker which is checking all conditions
            // and eventually searching for a new version.
            NewVersionWorker.enqueueNewVersionCheckingWork(app, false);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        sharedPrefEditor.putBoolean(KEY_IS_IN_BACKGROUND, false).apply();
        Log.d(TAG, "App moved to foreground");
    }

    @Override
    protected void onStop() {
        super.onStop();
        sharedPrefEditor.putBoolean(KEY_IS_IN_BACKGROUND, true).apply();
        Log.d(TAG, "App moved to background");
    }
    private void setupMainNavigation() {
        final var navigation = mainBinding.mainBottomNavigation;
        MainNavigationHelper.attachDownloadProgress(this, navigation);
        navigation.setSelectedItemId(R.id.main_navigation_home);
        navigation.getMenu().findItem(R.id.main_navigation_history)
                .setVisible(sharedPreferences.getBoolean(
                        getString(R.string.enable_watch_history_key), true));
        navigation.setOnItemSelectedListener(item -> {
            if (changingMainNavigation) {
                return true;
            }

            final int itemId = item.getItemId();
            if (itemId == R.id.main_navigation_home
                    || itemId == R.id.main_navigation_history) {
                navigateToMainDestination(itemId);
                return true;
            } else if (itemId == R.id.main_navigation_shorts) {
                navigateToMainDestination(itemId);
                return true;
            } else if (itemId == R.id.main_navigation_downloads) {
                return openDownloadsPage();
            } else if (itemId == R.id.main_navigation_settings) {
                NavigationHelper.openSettings(this);
                return true;
            }
            return false;
        });
    }

    public void navigateToMainDestination(final int destination) {
        if (destination == R.id.main_navigation_downloads) {
            openDownloadsPage();
            return;
        }
        final FragmentManager fragmentManager = getSupportFragmentManager();
        if (destination == R.id.main_navigation_history) {
            NavigationHelper.gotoMainFragment(fragmentManager);
            NavigationHelper.openStatisticFragment(fragmentManager);
            setMainNavigationSelection(destination);
        } else if (destination == R.id.main_navigation_shorts) {
            NavigationHelper.openShortsFragment(fragmentManager,
                    ServiceHelper.getSelectedServiceId(this));
            setMainNavigationSelection(destination);
        } else {
            NavigationHelper.gotoMainFragment(fragmentManager);
            setMainNavigationSelection(R.id.main_navigation_home);
        }
    }

    private void updateMainNavigationSelection() {
        setHomeChromeHidden(false);
        final Fragment fragment = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_holder);
        if (fragment instanceof MainFragment) {
            setMainNavigationSelection(R.id.main_navigation_home);
        } else if (fragment instanceof StatisticsPlaylistFragment) {
            setMainNavigationSelection(R.id.main_navigation_history);
        } else if (fragment instanceof ShortsFragment) {
            setMainNavigationSelection(R.id.main_navigation_shorts);
        } else if (fragment instanceof MissionsFragment) {
            setMainNavigationSelection(R.id.main_navigation_downloads);
        }
        updateToolbarBrandLogoVisibility();
        invalidateOptionsMenu();
        keepMiniPlayerOverlayOnTop();
    }

    /**
     * Opens Downloads inside MainActivity so the in-app video surface stays in the same window.
     *
     * @return true when Downloads was opened or is already visible
     */
    private boolean openDownloadsPage() {
        if (!PermissionHelper.checkStoragePermissions(
                this, PermissionHelper.DOWNLOADS_REQUEST_CODE)) {
            return false;
        }

        startService(new Intent(this, DownloadManagerService.class));
        final FragmentManager fragmentManager = getSupportFragmentManager();
        final Fragment current = fragmentManager.findFragmentById(R.id.fragment_holder);
        if (!(current instanceof MissionsFragment)) {
            fragmentManager.beginTransaction()
                    .replace(R.id.fragment_holder, new MissionsFragment(), "downloads")
                    .addToBackStack("downloads")
                    .commit();
            mainBinding.getRoot().post(this::invalidateOptionsMenu);
        }
        setMainNavigationSelection(R.id.main_navigation_downloads);
        return true;
    }

    private void keepMiniPlayerOverlayOnTop() {
        if (!miniMode || mainBinding == null || toolbarLayoutBinding == null) {
            return;
        }
        final View playerHolder = mainBinding.fragmentPlayerHolder;
        final View overlay = findViewById(R.id.floating_mini_overlay);
        if (overlay == null) {
            return;
        }
        // The video surface lives inside fragment_player_holder, not inside the touch overlay.
        // Bring the actual player container above the page fragment after every navigation.
        playerHolder.setVisibility(View.VISIBLE);
        playerHolder.bringToFront();
        overlay.setVisibility(View.VISIBLE);
        overlay.bringToFront();
        toolbarLayoutBinding.getRoot().bringToFront();
        mainBinding.mainBottomNavigation.bringToFront();
    }

    private void updateToolbarBrandLogoVisibility() {
        if (toolbarLayoutBinding == null) {
            return;
        }
        final Fragment fragment = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_holder);
        toolbarLayoutBinding.toolbarBrandLogo.setVisibility(
                fragment instanceof MainFragment ? View.VISIBLE : View.GONE);
    }

    private void setMainNavigationSelection(final int itemId) {
        changingMainNavigation = true;
        mainBinding.mainBottomNavigation.setSelectedItemId(itemId);
        changingMainNavigation = false;
    }


    /**
     * Hides or restores the Home feed chrome while the user scrolls.
     * The content area expands into the space released by the toolbar and bottom navigation.
     *
     * @param hidden whether the Home toolbar and bottom navigation should be hidden
     */
    public void setHomeChromeHidden(final boolean hidden) {
        if (mainBinding == null || toolbarLayoutBinding == null
                || homeChromeHidden == hidden) {
            return;
        }

        homeChromeHidden = hidden;
        final View toolbar = toolbarLayoutBinding.getRoot();
        final View bottomNavigation = mainBinding.mainBottomNavigation;
        final View fragmentHolder = mainBinding.fragmentHolder;

        final int toolbarHeight = toolbar.getHeight() > 0
                ? toolbar.getHeight() : dpToPx(48);
        final int bottomNavigationHeight = bottomNavigation.getHeight() > 0
                ? bottomNavigation.getHeight() : dpToPx(56);

        final ViewGroup.MarginLayoutParams contentParams =
                (ViewGroup.MarginLayoutParams) fragmentHolder.getLayoutParams();
        contentParams.topMargin = hidden ? 0 : dpToPx(48);
        contentParams.bottomMargin = hidden ? 0 : dpToPx(56);
        fragmentHolder.setLayoutParams(contentParams);

        toolbar.animate().cancel();
        bottomNavigation.animate().cancel();
        toolbar.animate()
                .translationY(hidden ? -toolbarHeight : 0)
                .setDuration(180)
                .start();
        bottomNavigation.animate()
                .translationY(hidden ? bottomNavigationHeight : 0)
                .setDuration(180)
                .start();
    }

    private int dpToPx(final int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onPictureInPictureModeChanged(final boolean isInPictureInPictureMode,
                                              @NonNull final android.content.res.Configuration
                                                      newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        inPictureInPicture = isInPictureInPictureMode;
        refreshPlayerSheetChrome();
        final Fragment player = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (player instanceof org.schabi.newpipe.fragments.detail.VideoDetailFragment) {
            ((org.schabi.newpipe.fragments.detail.VideoDetailFragment) player)
                    .setPictureInPictureChrome(isInPictureInPictureMode);
        }
    }

    // ---- Player page chrome and the in-app floating mini player ----

    private boolean miniMode;
    private boolean inPictureInPicture;
    private Drawable miniPlayerOriginalHolderBackground;
    private boolean miniPlayerHolderBackgroundSaved;
    private float miniTx;
    private float miniTy;
    private int miniVisualW;
    private int miniVisualH;

    private void setupPlayerSheetChrome() {
        final View playerHolder = Objects.requireNonNull(findViewById(R.id.fragment_player_holder));
        final BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(playerHolder);
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull final View bottomSheet, final int newState) {
                // A mini player is independent of the BottomSheet's transient state.
                // Navigation/layout passes can report COLLAPSED or DRAGGING even though the
                // user did not dismiss the mini player. Only the overlay tap/close button may
                // leave mini mode, so never exit it from this callback.
                if (!miniMode) {
                    applyPlayerSheetChrome(newState);
                }
            }

            @Override
            public void onSlide(@NonNull final View bottomSheet, final float slideOffset) {
            }
        });
        setupMiniPlayerOverlay();
        playerHolder.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (miniMode) {
                placeMiniPlayer();
            }
        });
        // Restoring the sheet state (e.g. after leaving fullscreen, which recreates the
        // activity) does not call the callback, so apply the chrome for the current state.
        playerHolder.post(() -> applyPlayerSheetChrome(behavior.getState()));
    }

    /**
     * The full player page keeps the top bar (header) and covers the rest of the screen,
     * without the bottom navigation, and nothing from Home may show behind it.
     *
     * @param state current bottom sheet state
     */
    private void applyPlayerSheetChrome(final int state) {
        if (miniMode) {
            return;
        }
        final View holder = mainBinding.fragmentPlayerHolder;
        final boolean expanded = state == BottomSheetBehavior.STATE_EXPANDED;
        mainBinding.mainBottomNavigation.setVisibility(expanded ? View.GONE : View.VISIBLE);
        mainBinding.fragmentHolder.setVisibility(expanded ? View.INVISIBLE : View.VISIBLE);
        if (expanded) {
            setHomeChromeHidden(false);
        }
        final ViewGroup.LayoutParams params = holder.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
            final boolean landscape = getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            final int rootHeight = mainBinding.getRoot().getHeight();
            final int toolbarHeight = toolbarLayoutBinding.getRoot().getHeight() > 0
                    ? toolbarLayoutBinding.getRoot().getHeight() : dpToPx(48);
            // The bottom sheet behavior already pushes the sheet down by
            // (parent height - sheet height), so the space for the header is made by
            // shortening the sheet. A top margin would be added on top of that (a gap).
            final boolean belowHeader = expanded && !landscape && !inPictureInPicture
                    && rootHeight > toolbarHeight;
            final int height = belowHeader ? rootHeight - toolbarHeight
                    : ViewGroup.LayoutParams.MATCH_PARENT;
            final int bottom = expanded ? 0 : dpToPx(56);
            if (margins.bottomMargin != bottom || margins.topMargin != 0
                    || margins.height != height) {
                margins.bottomMargin = bottom;
                margins.topMargin = 0;
                margins.height = height;
                holder.setLayoutParams(margins);
            }
        }
    }

    /** Re-applies the player page layout for the current bottom sheet state. */
    public void refreshPlayerSheetChrome() {
        applyPlayerSheetChrome(BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder)
                .getState());
    }

    private org.schabi.newpipe.fragments.detail.VideoDetailFragment getVideoDetailFragment() {
        final Fragment f = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        return f instanceof org.schabi.newpipe.fragments.detail.VideoDetailFragment
                ? (org.schabi.newpipe.fragments.detail.VideoDetailFragment) f : null;
    }

    public boolean isMiniPlayerActive() {
        return miniMode;
    }

    /** YouTube-like mini player: the playing video shrinks into a draggable floating window. */
    public void enterMiniPlayer() {
        final org.schabi.newpipe.fragments.detail.VideoDetailFragment detail =
                getVideoDetailFragment();
        if (miniMode || detail == null) {
            return;
        }
        final View holder = mainBinding.fragmentPlayerHolder;
        final View overlay = findViewById(R.id.floating_mini_overlay);
        final View root = mainBinding.getRoot();
        final int screenW = root.getWidth() > 0 ? root.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        final int screenH = root.getHeight() > 0 ? root.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        int areaH = detail.getVideoAreaHeight();
        if (areaH <= 0) {
            areaH = screenW * 9 / 16;
        }
        final float scale = Math.min(0.58f, dpToPx(230) / (float) screenW);
        miniVisualW = Math.round(screenW * scale);
        miniVisualH = Math.round(areaH * scale);
        miniMode = true;
        if (!miniPlayerHolderBackgroundSaved) {
            miniPlayerOriginalHolderBackground = holder.getBackground();
            miniPlayerHolderBackgroundSaved = true;
        }
        final GradientDrawable roundedPlayerBackground = new GradientDrawable();
        roundedPlayerBackground.setColor(android.graphics.Color.BLACK);
        roundedPlayerBackground.setCornerRadius(dpToPx(12));
        holder.setBackground(roundedPlayerBackground);
        holder.setClipToOutline(true);
        // Dragging the floating window must never drag/settle the (scaled) bottom sheet below it.
        BottomSheetBehavior.from(holder).setDraggable(false);
        final android.view.ViewTreeObserver vto = root.getViewTreeObserver();
        if (vto.isAlive()) {
            vto.removeOnPreDrawListener(miniPlacementListener);
            vto.addOnPreDrawListener(miniPlacementListener);
        }

        detail.setMiniPlayerChrome(true);
        mainBinding.mainBottomNavigation.setVisibility(View.VISIBLE);
        mainBinding.fragmentHolder.setVisibility(View.VISIBLE);
        toolbarLayoutBinding.getRoot().setVisibility(View.VISIBLE);

        final CoordinatorLayout.LayoutParams lp =
                (CoordinatorLayout.LayoutParams) holder.getLayoutParams();
        lp.width = screenW;
        lp.height = areaH;
        lp.topMargin = 0;
        lp.bottomMargin = 0;
        lp.gravity = Gravity.TOP | Gravity.START;
        holder.setLayoutParams(lp);
        holder.setPivotX(0);
        holder.setPivotY(0);
        holder.setScaleX(scale);
        holder.setScaleY(scale);

        final ViewGroup.LayoutParams olp = overlay.getLayoutParams();
        olp.width = miniVisualW;
        olp.height = miniVisualH;
        overlay.setLayoutParams(olp);

        miniTx = screenW - miniVisualW - dpToPx(12);
        miniTy = screenH - miniVisualH - dpToPx(56 + 12);
        placeMiniPlayer();
        holder.post(this::placeMiniPlayer);
        overlay.setVisibility(View.VISIBLE);
        keepMiniPlayerOverlayOnTop();
        updateMiniPlayPauseIcon();
    }

    /** Returns from the floating mini player to the full player page. */
    public void exitMiniPlayer() {
        if (!miniMode) {
            return;
        }
        miniMode = false;
        final View holder = mainBinding.fragmentPlayerHolder;
        final View overlay = findViewById(R.id.floating_mini_overlay);
        final android.view.ViewTreeObserver vto = mainBinding.getRoot().getViewTreeObserver();
        if (vto.isAlive()) {
            vto.removeOnPreDrawListener(miniPlacementListener);
        }
        BottomSheetBehavior.from(holder).setDraggable(true);
        overlay.setVisibility(View.GONE);
        holder.setScaleX(1f);
        holder.setScaleY(1f);
        holder.setClipToOutline(false);
        if (miniPlayerHolderBackgroundSaved) {
            holder.setBackground(miniPlayerOriginalHolderBackground);
            miniPlayerOriginalHolderBackground = null;
            miniPlayerHolderBackgroundSaved = false;
        }
        holder.setTranslationX(0);
        holder.setTranslationY(0);
        final CoordinatorLayout.LayoutParams lp =
                (CoordinatorLayout.LayoutParams) holder.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        holder.setLayoutParams(lp);
        final org.schabi.newpipe.fragments.detail.VideoDetailFragment detail =
                getVideoDetailFragment();
        if (detail != null) {
            detail.setMiniPlayerChrome(false);
        }
        applyPlayerSheetChrome(BottomSheetBehavior.from(holder).getState());
    }

    /**
     * The bottom sheet behavior re-applies its own top offset after every layout pass (and when
     * a drag settles), without a layout callback for us. Re-checking right before each draw keeps
     * the scaled player exactly under the floating frame instead of jumping elsewhere.
     */
    private final android.view.ViewTreeObserver.OnPreDrawListener miniPlacementListener = () -> {
        if (miniMode) {
            placeMiniPlayer();
        }
        return true;
    };

    private void placeMiniPlayer() {
        final View holder = mainBinding.fragmentPlayerHolder;
        final View overlay = findViewById(R.id.floating_mini_overlay);
        // The bottom sheet behavior decides the sheet's own top/left, so move relative to it.
        final float holderTx = miniTx - holder.getLeft();
        final float holderTy = miniTy - holder.getTop();
        if (holder.getTranslationX() != holderTx) {
            holder.setTranslationX(holderTx);
        }
        if (holder.getTranslationY() != holderTy) {
            holder.setTranslationY(holderTy);
        }
        if (overlay.getTranslationX() != miniTx) {
            overlay.setTranslationX(miniTx);
        }
        if (overlay.getTranslationY() != miniTy) {
            overlay.setTranslationY(miniTy);
        }
    }

    private void updateMiniPlayPauseIcon() {
        final org.schabi.newpipe.fragments.detail.VideoDetailFragment detail =
                getVideoDetailFragment();
        final android.widget.ImageButton play = findViewById(R.id.floating_mini_play);
        play.setImageResource(detail != null && detail.isMiniPlaying()
                ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
    }

    private void setupMiniPlayerOverlay() {
        final View overlay = findViewById(R.id.floating_mini_overlay);
        final android.widget.ImageButton play = findViewById(R.id.floating_mini_play);
        final android.widget.ImageButton close = findViewById(R.id.floating_mini_close);
        play.setOnClickListener(v -> {
            final org.schabi.newpipe.fragments.detail.VideoDetailFragment detail =
                    getVideoDetailFragment();
            if (detail != null) {
                detail.toggleMiniPlayback();
            }
            overlay.postDelayed(this::updateMiniPlayPauseIcon, 250);
        });
        close.setOnClickListener(v -> {
            sendBroadcast(new Intent(
                    org.schabi.newpipe.player.notification.NotificationConstants.ACTION_CLOSE)
                    .setPackage(getPackageName()));
            final View holder = mainBinding.fragmentPlayerHolder;
            exitMiniPlayer();
            BottomSheetBehavior.from(holder).setState(BottomSheetBehavior.STATE_COLLAPSED);
        });
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        overlay.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private float startTx;
            private float startTy;
            private boolean dragging;

            @Override
            public boolean onTouch(final View v, final MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startTx = miniTx;
                        startTy = miniTy;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        final float dx = event.getRawX() - downX;
                        final float dy = event.getRawY() - downY;
                        if (!dragging && Math.hypot(dx, dy) > slop) {
                            dragging = true;
                        }
                        if (dragging) {
                            final View root = mainBinding.getRoot();
                            miniTx = Math.max(0, Math.min(startTx + dx,
                                    root.getWidth() - miniVisualW));
                            miniTy = Math.max(0, Math.min(startTy + dy,
                                    root.getHeight() - miniVisualH));
                            placeMiniPlayer();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        if (!dragging) {
                            exitMiniPlayer();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void openFullPlayer() {
        openMiniPlayerIfMissing();
        final View playerHolder = findViewById(R.id.fragment_player_holder);
        playerHolder.setVisibility(View.VISIBLE);
        playerHolder.post(() -> BottomSheetBehavior.from(playerHolder)
                .setState(BottomSheetBehavior.STATE_EXPANDED));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (!isChangingConfigurations()) {
            StateSaver.clearStateFiles();
        }
        if (broadcastReceiver != null) {
            unregisterReceiver(broadcastReceiver);
        }
    }

    @Override
    protected void onResume() {
        // Change the date format to match the selected language on resume
        Localization.initPrettyTime(Localization.resolvePrettyTime());
        super.onResume();

        if (sharedPreferences.getBoolean(Constants.KEY_THEME_CHANGE, false)) {
            if (DEBUG) {
                Log.d(TAG, "Theme has changed, recreating activity...");
            }
            sharedPrefEditor.putBoolean(Constants.KEY_THEME_CHANGE, false).apply();
            ActivityCompat.recreate(this);
        }

        if (sharedPreferences.getBoolean(Constants.KEY_MAIN_PAGE_CHANGE, false)) {
            if (DEBUG) {
                Log.d(TAG, "main page has changed, recreating main fragment...");
            }
            sharedPrefEditor.putBoolean(Constants.KEY_MAIN_PAGE_CHANGE, false).apply();
            NavigationHelper.openMainActivity(this);
        }

        final boolean isHistoryEnabled = sharedPreferences.getBoolean(
                getString(R.string.enable_watch_history_key), true);
        mainBinding.mainBottomNavigation.getMenu()
                .findItem(R.id.main_navigation_history).setVisible(isHistoryEnabled);
        updateMainNavigationSelection();
        keepMiniPlayerOverlayOnTop();
    }

    @Override
    protected void onNewIntent(final Intent intent) {
        if (DEBUG) {
            Log.d(TAG, "onNewIntent() called with: intent = [" + intent + "]");
        }
        if (intent != null) {
            // Return if launched from a launcher (e.g. Nova Launcher, Pixel Launcher ...)
            // to not destroy the already created backstack
            final String action = intent.getAction();
            if ((action != null && action.equals(Intent.ACTION_MAIN))
                    && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
                return;
            }
            if (intent.hasExtra(EXTRA_MAIN_NAVIGATION_DESTINATION)) {
                super.onNewIntent(intent);
                setIntent(intent);
                navigateToMainDestination(intent.getIntExtra(
                        EXTRA_MAIN_NAVIGATION_DESTINATION, R.id.main_navigation_home));
                return;
            }
        }

        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent event) {
        final Fragment fragment = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (fragment instanceof OnKeyDownListener
                && !bottomSheetHiddenOrCollapsed()) {
            // Provide keyDown event to fragment which then sends this event
            // to the main player service
            return ((OnKeyDownListener) fragment).onKeyDown(keyCode)
                    || super.onKeyDown(keyCode, event);
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (DEBUG) {
            Log.d(TAG, "onBackPressed() called");
        }

        // In case bottomSheet is not visible on the screen or collapsed we can assume that the user
        // interacts with a fragment inside fragment_holder so all back presses should be
        // handled by it
        if (miniMode || bottomSheetHiddenOrCollapsed()) {
            final FragmentManager fm = getSupportFragmentManager();
            final Fragment fragment = fm.findFragmentById(R.id.fragment_holder);
            // If current fragment implements BackPressable (i.e. can/wanna handle back press)
            // delegate the back press to it
            if (fragment instanceof BackPressable) {
                if (((BackPressable) fragment).onBackPressed()) {
                    return;
                }
            } else if (fragment instanceof CommentRepliesFragment) {
                // expand DetailsFragment if CommentRepliesFragment was opened
                // to show the top level comments again
                // Expand DetailsFragment if CommentRepliesFragment was opened
                // and no other CommentRepliesFragments are on top of the back stack
                // to show the top level comments again.
                openDetailFragmentFromCommentReplies(fm, false);
            }

        } else {
            final Fragment fragmentPlayer = getSupportFragmentManager()
                    .findFragmentById(R.id.fragment_player_holder);
            // If current fragment implements BackPressable (i.e. can/wanna handle back press)
            // delegate the back press to it
            if (fragmentPlayer instanceof BackPressable) {
                if (!((BackPressable) fragmentPlayer).onBackPressed()) {
                    BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder)
                            .setState(BottomSheetBehavior.STATE_COLLAPSED);
                }
                return;
            }
        }

        if (getSupportFragmentManager().getBackStackEntryCount() == 1) {
            finish();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onRequestPermissionsResult(final int requestCode,
                                           @NonNull final String[] permissions,
                                           @NonNull final int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        for (final int i : grantResults) {
            if (i == PackageManager.PERMISSION_DENIED) {
                return;
            }
        }
        switch (requestCode) {
            case PermissionHelper.DOWNLOADS_REQUEST_CODE:
                openDownloadsPage();
                break;
            case PermissionHelper.DOWNLOAD_DIALOG_REQUEST_CODE:
                final Fragment fragment = getSupportFragmentManager()
                        .findFragmentById(R.id.fragment_player_holder);
                if (fragment instanceof VideoDetailFragment) {
                    ((VideoDetailFragment) fragment).openDownloadDialog();
                }
                break;
            case PermissionHelper.POST_NOTIFICATIONS_REQUEST_CODE:
                NotificationWorker.initialize(this);
                break;
        }
    }

    /**
     * Implement the following diagram behavior for the up button:
     * <pre>
     *              +---------------+
     *              |  Main Screen  +----+
     *              +-------+-------+    |
     *                      |            |
     *                      ▲ Up         | Search Button
     *                      |            |
     *                 +----+-----+      |
     *    +------------+  Search  |◄-----+
     *    |            +----+-----+
     *    |   Open          |
     *    |  something      ▲ Up
     *    |                 |
     *    |    +------------+-------------+
     *    |    |                          |
     *    |    |  Video    <->  Channel   |
     *    +---►|  Channel  <->  Playlist  |
     *         |  Video    <->  ....      |
     *         |                          |
     *         +--------------------------+
     * </pre>
     */
    private void onHomeButtonPressed() {
        final FragmentManager fm = getSupportFragmentManager();
        final Fragment fragment = fm.findFragmentById(R.id.fragment_holder);

        if (fragment instanceof CommentRepliesFragment) {
            // Expand DetailsFragment if CommentRepliesFragment was opened
            // and no other CommentRepliesFragments are on top of the back stack
            // to show the top level comments again.
            openDetailFragmentFromCommentReplies(fm, true);
        } else if (!NavigationHelper.tryGotoSearchFragment(fm)) {
            // If search fragment wasn't found in the backstack go to the main fragment
            NavigationHelper.gotoMainFragment(fm);
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Menu
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        if (DEBUG) {
            Log.d(TAG, "onCreateOptionsMenu() called with: menu = [" + menu + "]");
        }
        super.onCreateOptionsMenu(menu);
        final Fragment fragment =
                getSupportFragmentManager().findFragmentById(R.id.fragment_holder);
        getMenuInflater().inflate(fragment instanceof MissionsFragment
                ? R.menu.download_menu : R.menu.menu_main_fragment, menu);

        if (!(fragment instanceof SearchFragment)) {
            toolbarLayoutBinding.toolbarSearchContainer.getRoot().setVisibility(View.GONE);
        }
        updateToolbarBrandLogoVisibility();

        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(false);
        }

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull final MenuItem item) {
        if (DEBUG) {
            Log.d(TAG, "onOptionsItemSelected() called with: item = [" + item + "]");
        }

        if (item.getItemId() == android.R.id.home) {
            onHomeButtonPressed();
            return true;
        } else if (item.getItemId() == R.id.action_search) {
            try {
                NavigationHelper.openSearchFragment(getSupportFragmentManager(),
                        ServiceHelper.getSelectedServiceId(this), "");
            } catch (final Exception e) {
                ErrorUtil.showUiErrorSnackbar(this, "Opening search fragment", e);
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Init
    //////////////////////////////////////////////////////////////////////////*/

    private void initFragments() {
        if (DEBUG) {
            Log.d(TAG, "initFragments() called");
        }
        StateSaver.clearStateFiles();
        if (getIntent() != null && getIntent().hasExtra(Constants.KEY_LINK_TYPE)) {
            // When user watch a video inside popup and then tries to open the video in main player
            // while the app is closed he will see a blank fragment on place of kiosk.
            // Let's open it first
            if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
                NavigationHelper.openMainFragment(getSupportFragmentManager());
            }

            handleIntent(getIntent());
        } else {
            NavigationHelper.gotoMainFragment(getSupportFragmentManager());
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Utils
    //////////////////////////////////////////////////////////////////////////*/

    private void handleIntent(final Intent intent) {
        try {
            if (DEBUG) {
                Log.d(TAG, "handleIntent() called with: intent = [" + intent + "]");
            }

            if (intent.hasExtra(Constants.KEY_LINK_TYPE)) {
                final String url = intent.getStringExtra(Constants.KEY_URL);
                final int serviceId = intent.getIntExtra(Constants.KEY_SERVICE_ID, 0);
                String title = intent.getStringExtra(Constants.KEY_TITLE);
                if (title == null) {
                    title = "";
                }

                final StreamingService.LinkType linkType = ((StreamingService.LinkType) intent
                        .getSerializableExtra(Constants.KEY_LINK_TYPE));
                assert linkType != null;
                switch (linkType) {
                    case STREAM:
                        final String intentCacheKey = intent.getStringExtra(
                                Player.PLAY_QUEUE_KEY);
                        final PlayQueue playQueue = intentCacheKey != null
                                ? SerializedCache.getInstance()
                                .take(intentCacheKey, PlayQueue.class)
                                : null;

                        final boolean switchingPlayers = intent.getBooleanExtra(
                                VideoDetailFragment.KEY_SWITCHING_PLAYERS, false);
                        NavigationHelper.openVideoDetailFragment(
                                getApplicationContext(), getSupportFragmentManager(),
                                serviceId, url, title, playQueue, switchingPlayers);
                        break;
                    case CHANNEL:
                        NavigationHelper.openChannelFragment(getSupportFragmentManager(),
                                serviceId, url, title);
                        break;
                    case PLAYLIST:
                        NavigationHelper.openPlaylistFragment(getSupportFragmentManager(),
                                serviceId, url, title);
                        break;
                }
            } else if (intent.hasExtra(Constants.KEY_OPEN_SEARCH)) {
                String searchString = intent.getStringExtra(Constants.KEY_SEARCH_STRING);
                if (searchString == null) {
                    searchString = "";
                }
                final int serviceId = intent.getIntExtra(Constants.KEY_SERVICE_ID, 0);
                NavigationHelper.openSearchFragment(
                        getSupportFragmentManager(),
                        serviceId,
                        searchString);

            } else {
                NavigationHelper.gotoMainFragment(getSupportFragmentManager());
            }
        } catch (final Exception e) {
            ErrorUtil.showUiErrorSnackbar(this, "Handling intent", e);
        }
    }

    private void openMiniPlayerIfMissing() {
        if (MiniPlayerDismissal.isDismissed()) {
            return;
        }
        final Fragment fragmentPlayer = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (fragmentPlayer == null) {
            // We still don't have a fragment attached to the activity. It can happen when a user
            // started popup or background players without opening a stream inside the fragment.
            // Adding it in a collapsed state (only mini player will be visible).
            NavigationHelper.showMiniPlayer(getSupportFragmentManager());
        }
    }

    private void openMiniPlayerUponPlayerStarted() {
        if (getIntent().getSerializableExtra(Constants.KEY_LINK_TYPE)
                == StreamingService.LinkType.STREAM) {
            // handleIntent() already takes care of opening video detail fragment
            // due to an intent containing a STREAM link
            return;
        }

        if (PlayerHolder.getInstance().isPlayerOpen()) {
            // if the player is already open, no need for a broadcast receiver
            openMiniPlayerIfMissing();
        } else {
            // listen for player start intent being sent around
            broadcastReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(final Context context, final Intent intent) {
                    if (Objects.equals(intent.getAction(),
                            VideoDetailFragment.ACTION_PLAYER_STARTED)
                            && PlayerHolder.getInstance().isPlayerOpen()) {
                        MiniPlayerDismissal.restoreForNewPlayback();
                        openMiniPlayerIfMissing();
                        // At this point the player is added 100%, we can unregister. Other actions
                        // are useless since the fragment will not be removed after that.
                        unregisterReceiver(broadcastReceiver);
                        broadcastReceiver = null;
                    }
                }
            };
            final IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(VideoDetailFragment.ACTION_PLAYER_STARTED);
            ContextCompat.registerReceiver(this, broadcastReceiver, intentFilter,
                    ContextCompat.RECEIVER_EXPORTED);

            // If the PlayerHolder is not bound yet, but the service is running, try to bind to it.
            // Once the connection is established, the ACTION_PLAYER_STARTED will be sent.
            PlayerHolder.getInstance().tryBindIfNeeded(this);
        }
    }

    private void openDetailFragmentFromCommentReplies(
            @NonNull final FragmentManager fm,
            final boolean popBackStack
    ) {
        // obtain the name of the fragment under the replies fragment that's going to be popped
        @Nullable final String fragmentUnderEntryName;
        if (fm.getBackStackEntryCount() < 2) {
            fragmentUnderEntryName = null;
        } else {
            fragmentUnderEntryName = fm.getBackStackEntryAt(fm.getBackStackEntryCount() - 2)
                    .getName();
        }

        // the root comment is the comment for which the user opened the replies page
        @Nullable final CommentRepliesFragment repliesFragment =
                (CommentRepliesFragment) fm.findFragmentByTag(CommentRepliesFragment.TAG);
        @Nullable final CommentsInfoItem rootComment =
                repliesFragment == null ? null : repliesFragment.getCommentsInfoItem();

        // sometimes this function pops the backstack, other times it's handled by the system
        if (popBackStack) {
            fm.popBackStackImmediate();
        }

        // only expand the bottom sheet back if there are no more nested comment replies fragments
        // stacked under the one that is currently being popped
        if (CommentRepliesFragment.TAG.equals(fragmentUnderEntryName)) {
            return;
        }

        final BottomSheetBehavior<FragmentContainerView> behavior = BottomSheetBehavior
                .from(mainBinding.fragmentPlayerHolder);
        // do not return to the comment if the details fragment was closed
        if (behavior.getState() == BottomSheetBehavior.STATE_HIDDEN) {
            return;
        }

        // scroll to the root comment once the bottom sheet expansion animation is finished
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull final View bottomSheet,
                                       final int newState) {
                if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                    final Fragment detailFragment = fm.findFragmentById(
                            R.id.fragment_player_holder);
                    if (detailFragment instanceof VideoDetailFragment && rootComment != null) {
                        // should always be the case
                        ((VideoDetailFragment) detailFragment).scrollToComment(rootComment);
                    }
                    behavior.removeBottomSheetCallback(this);
                }
            }

            @Override
            public void onSlide(@NonNull final View bottomSheet, final float slideOffset) {
                // not needed, listener is removed once the sheet is expanded
            }
        });

        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private boolean bottomSheetHiddenOrCollapsed() {
        final BottomSheetBehavior<FrameLayout> bottomSheetBehavior =
                BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder);

        final int sheetState = bottomSheetBehavior.getState();
        return sheetState == BottomSheetBehavior.STATE_HIDDEN
                || sheetState == BottomSheetBehavior.STATE_COLLAPSED;
    }

    private void showKeepAndroidDialog() {
        final var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        final var lastCheckKey = getString(R.string.kao_last_checked_key);
        final var lastCheck = Instant.ofEpochMilli(prefs.getLong(lastCheckKey, 0));
        final var now = Instant.now();

        if (lastCheck.plus(30, ChronoUnit.DAYS).isBefore(now)) {
            final String detailsUrl = getKeepAndroidOpenDetailsUrl();

            final var dialog = new AlertDialog.Builder(this)
                    .setTitle("Keep Android Open")
                    .setCancelable(false)
                    .setMessage(R.string.kao_dialog_warning)
                    .setPositiveButton(android.R.string.ok, (d, w) -> prefs.edit()
                            .putLong(lastCheckKey, now.toEpochMilli())
                            .apply())
                    .setNeutralButton(R.string.kao_dialog_more_info, null)
                    .show();

            // If we use setNeutralButton/setNegativeButton, dialog will close after pressing the
            // buttons, but we want it to close only when positive button is pressed
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                    .setOnClickListener(v -> ShareUtils.openUrlInBrowser(this, detailsUrl));
        }
    }

    @NonNull
    private static String getKeepAndroidOpenDetailsUrl() {
        final var supportedLanguages = List.of("fr", "de", "ca", "es", "id", "it", "pl",
                "pt", "cs", "sk", "fa", "ar", "tr", "el", "th", "ru", "uk", "ko", "zh", "ja");
        final String kaoBaseUrl = "https://keepandroidopen.org/";
        final var locale = Localization.getAppLocale();
        if (supportedLanguages.contains(locale.getLanguage())) {
            if ("zh".equals(locale.getLanguage())) {
                return kaoBaseUrl + ("TW".equals(locale.getCountry()) ? "zh-TW" : "zh-CN");
            } else {
                return kaoBaseUrl + locale.getLanguage();
            }
        } else {
            return kaoBaseUrl;
        }
    }

    private void showApi23RequirementDialog() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return; // only show dialog on the devices that will stop being supported
        }

        final var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        final var shownKey = getString(R.string.api23_requirement_dialog_shown_key);
        if (prefs.getBoolean(shownKey, false)) {
            return; // dialog was already shown in the past, no need to show it again
        }

        final var dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.api23_requirement_dialog_title)
                .setCancelable(false)
                .setMessage(R.string.api23_requirement_dialog_message)
                .setPositiveButton(android.R.string.ok, (d, w) -> prefs.edit()
                        .putBoolean(shownKey, true)
                        .apply())
                .setNegativeButton(R.string.api23_requirement_dialog_blogpost, null)
                .show();

        // If we use setNegativeButton, dialog will close after pressing the button,
        // but we want it to close only when positive button is pressed
        final var blogpostUrl = "https://newpipe.net/blog/pinned/announcement/drop-android-5/";
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                .setOnClickListener(v -> ShareUtils.openUrlInBrowser(this, blogpostUrl));
    }
}
