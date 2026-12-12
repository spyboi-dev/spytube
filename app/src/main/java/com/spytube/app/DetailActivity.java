package com.spytube.app;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.spytube.app.api.ApiClient;
import com.spytube.app.api.TmdbService;
import com.spytube.app.models.MediaItem;
import com.spytube.app.models.MovieDetails;
import com.spytube.app.models.TvDetails;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DetailActivity extends AppCompatActivity {

    private MediaItem media;
    private int selectedSeason = 1;
    private int selectedEpisode = 1;
    private int movieRuntime = 0;
    private int tvSeasonsCount = 0;
    private boolean overviewExpanded = false;
    private TmdbService tmdbService;
    private LinearLayout episodesContainer;
    private LinearLayout metaContainer;
    private LinearLayout genreChipsContainer;
    private View genreScroll;
    private TextView overviewView;
    private TextView overviewToggle;
    private android.webkit.WebView trailerWebView;
    private boolean isMuted = true;
    private java.util.List<com.spytube.app.models.SeasonDetailResponse.Episode> currentSeasonEpisodes;
    // Incremented per season request so a slow earlier response can never
    // overwrite the season the user actually picked
    private int seasonLoadGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);
        // iOS navigation push: slide in from the trailing edge.
        overridePendingTransition(R.anim.ios_push_in, R.anim.ios_push_out);

        // Native layout directly; the XML back pill is the only chrome here
        android.view.View nativeRoot = getLayoutInflater().inflate(R.layout.activity_detail, null);
        setContentView(nativeRoot);
        startAppLogic();

        com.spytube.app.ui.theme.SystemUiHelper.hideStatusBar(getWindow());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            com.spytube.app.ui.theme.SystemUiHelper.hideStatusBar(getWindow());
        }
    }

    public void startAppLogic() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                media = getIntent().getSerializableExtra("media", MediaItem.class);
            } else {
                media = (MediaItem) getIntent().getSerializableExtra("media");
            }
        } catch (Exception e) {
            Toast.makeText(this, "Error loading content", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        if (media == null) {
            String tmdbId = getIntent().getStringExtra("id");
            if (tmdbId != null && !tmdbId.isEmpty()) {
                media = new MediaItem();
                try { media.id = Integer.parseInt(tmdbId); } catch (Exception ignored) {}
                media.title = getIntent().getStringExtra("title");
                media.name = getIntent().getStringExtra("name");
                media.mediaType = getIntent().getStringExtra("media_type");
                media.posterPath = getIntent().getStringExtra("poster_path");
            }
        }

        if (media == null) {
            Toast.makeText(this, "Content not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        tmdbService = ApiClient.getTmdbService();
        initViews();
    }

    private void initViews() {
        View heroTopBar = findViewById(R.id.hero_top_bar);
        View stickyHeaderBg = findViewById(R.id.sticky_header_bg);
        androidx.core.widget.NestedScrollView detailScroll = findViewById(R.id.detail_scroll);
        ImageView btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> {
                finish();
                overridePendingTransition(R.anim.ios_pop_in, R.anim.ios_pop_out);
            });
        }
        if (heroTopBar != null) {
            final int padH = dpToPx(16);
            final int padB = dpToPx(10);
            ViewCompat.setOnApplyWindowInsetsListener(heroTopBar, (v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
                int topPad = Math.max(dpToPx(14), bars.top + dpToPx(8));
                v.setPadding(padH, topPad, padH, padB);
                if (stickyHeaderBg != null) {
                    android.view.ViewGroup.LayoutParams lp = stickyHeaderBg.getLayoutParams();
                    lp.height = topPad + dpToPx(64);
                    stickyHeaderBg.setLayoutParams(lp);
                }
                return insets;
            });
            ViewCompat.requestApplyInsets(heroTopBar);
        }
        if (detailScroll != null && stickyHeaderBg != null) {
            final float fadeRange = dpToPx(180);
            final android.widget.TextView inlineTitleView = findViewById(R.id.inline_title);
            final android.view.View miniPlayView = findViewById(R.id.btn_play_mini);
            detailScroll.setOnScrollChangeListener((androidx.core.widget.NestedScrollView.OnScrollChangeListener)
                    (v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                        float alpha = Math.max(0f, Math.min(1f, scrollY / fadeRange));
                        stickyHeaderBg.setAlpha(alpha);
                        if (inlineTitleView != null) {
                            if (media != null && inlineTitleView.getText().length() == 0) {
                                inlineTitleView.setText(media.getDisplayTitle());
                            }
                            inlineTitleView.setAlpha(alpha);
                        }
                        if (miniPlayView != null) {
                            miniPlayView.setAlpha(alpha);
                            miniPlayView.setClickable(alpha > 0.5f);
                        }
                    });
        }

        ImageView backdrop = findViewById(R.id.backdrop);
        TextView title = findViewById(R.id.title);
        metaContainer = findViewById(R.id.meta_container);
        overviewView = findViewById(R.id.overview);
        overviewToggle = findViewById(R.id.btn_overview_toggle);
        Button btnPlay = findViewById(R.id.btn_play);
        android.view.View miniPlay = findViewById(R.id.btn_play_mini);
        if (miniPlay != null && btnPlay != null) {
            miniPlay.setOnClickListener(v -> btnPlay.performClick());
        }
        LinearLayout seasonContainer = findViewById(R.id.season_container);
        episodesContainer = findViewById(R.id.episodes_container);
        genreScroll = findViewById(R.id.genre_scroll);
        genreChipsContainer = findViewById(R.id.genre_chips_container);

        title.setText(media.getDisplayTitle());
        renderMetaRow();
        bindSynopsis(media.overview);

        String backdropUrl = media.backdropPath != null
                ? "https://image.tmdb.org/t/p/w1280" + media.backdropPath
                : (media.posterPath != null ? "https://image.tmdb.org/t/p/w780" + media.posterPath : null);
        if (backdropUrl != null) {
            Glide.with(this).load(backdropUrl).into(backdrop);
        }

        if (media.genreIds != null && !media.genreIds.isEmpty()) {
            java.util.Map<Integer, String> genreMap = new java.util.HashMap<>();
            genreMap.put(28, "Action"); genreMap.put(12, "Adventure"); genreMap.put(16, "Animation");
            genreMap.put(35, "Comedy"); genreMap.put(80, "Crime"); genreMap.put(99, "Documentary");
            genreMap.put(18, "Drama"); genreMap.put(10751, "Family"); genreMap.put(14, "Fantasy");
            genreMap.put(36, "History"); genreMap.put(27, "Horror"); genreMap.put(10402, "Music");
            genreMap.put(9648, "Mystery"); genreMap.put(10749, "Romance"); genreMap.put(878, "Sci-Fi");
            genreMap.put(10770, "TV Movie"); genreMap.put(53, "Thriller"); genreMap.put(10752, "War");
            genreMap.put(37, "Western"); genreMap.put(10759, "Action"); genreMap.put(10762, "Kids");
            genreMap.put(10763, "News"); genreMap.put(10764, "Reality"); genreMap.put(10765, "Sci-Fi");
            genreMap.put(10766, "Soap"); genreMap.put(10767, "Talk"); genreMap.put(10768, "Politics");

            java.util.List<String> names = new java.util.ArrayList<>();
            for (Integer genreId : media.genreIds) {
                String name = genreMap.get(genreId);
                if (name != null && !names.contains(name)) {
                    names.add(name);
                }
            }
            populateGenresFromNames(names);
        }

        btnPlay.setOnClickListener(v -> playContent());
        ImageView btnDownload = findViewById(R.id.btn_download);
        btnDownload.setOnClickListener(v -> {
            if (media.isTv()) {
                Toast.makeText(this, "Please scroll down to download individual episodes.", Toast.LENGTH_LONG).show();
                return;
            }
            String searchTitle = media.title != null ? media.title : media.name;
            if (searchTitle == null || searchTitle.isEmpty()) {
                Toast.makeText(this, "No title to search", Toast.LENGTH_SHORT).show();
                return;
            }
            
            // Check if already downloaded
            java.util.Map<String, String> downloadMeta = com.spytube.app.models.HiCineDownloadManager.INSTANCE.getCompletedDownloadMetaById(this, String.valueOf(media.id), media.isTv(), 0, 0, searchTitle);
            if (downloadMeta != null && downloadMeta.containsKey("downloadId")) {
                new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog)
                    .setTitle("Delete Download")
                    .setMessage("Remove " + searchTitle + " from device?")
                    .setPositiveButton("Delete", (d, w) -> {
                        com.spytube.app.models.HiCineDownloadManager.INSTANCE.removeDownloadAndFile(this, Long.parseLong(downloadMeta.get("downloadId")));
                        Toast.makeText(this, "Download removed", Toast.LENGTH_SHORT).show();
                        refreshDownloadStateUI();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
                return;
            }

            String posterUrl = (media.posterPath != null) ? "https://image.tmdb.org/t/p/w500" + media.posterPath : null;
            searchAndDownload(searchTitle, String.valueOf(media.id), false, null, null, posterUrl);
        });

        loadCredits();
        loadTitleLogo();
        loadSimilar();
        loadTrailer();

        if (media.isTv()) {
            seasonContainer.setVisibility(View.VISIBLE);
            loadSeasons();
        } else {
            seasonContainer.setVisibility(View.GONE);
            loadMovieDetails();
        }
    }

    private void renderMetaRow() {
        if (metaContainer == null || media == null) return;
        metaContainer.removeAllViews();

        boolean hasItem = false;
        if (media.voteAverage > 0) {
            TextView ratingTv = new TextView(this);
            ratingTv.setText("★ " + media.getRating());
            int ratingColor = media.voteAverage >= 7.0 ? 0xFF46D369
                    : media.voteAverage >= 5.0 ? 0xFFFFB84D : 0xFFFF6B6B;
            ratingTv.setTextColor(ratingColor);
            ratingTv.setTextSize(13);
            ratingTv.setTypeface(null, android.graphics.Typeface.BOLD);
            metaContainer.addView(ratingTv);
            hasItem = true;
        }

        String year = media.getYear();
        if (year != null && !year.isEmpty() && !"N/A".equals(year)) {
            if (hasItem) addMetaDot();
            TextView yearTv = new TextView(this);
            yearTv.setText(year);
            yearTv.setTextColor(0xFFE2E2F0);
            yearTv.setTextSize(13);
            metaContainer.addView(yearTv);
            hasItem = true;
        }

        if (hasItem) addMetaDot();
        addMetaBadge(media.isTv() ? "SERIES" : "MOVIE");

        if (!media.isTv() && movieRuntime > 0) {
            addMetaDot();
            TextView runtimeTv = new TextView(this);
            runtimeTv.setText(formatRuntime(movieRuntime));
            runtimeTv.setTextColor(0xFFC4C4D4);
            runtimeTv.setTextSize(13);
            metaContainer.addView(runtimeTv);
        } else if (media.isTv() && tvSeasonsCount > 0) {
            addMetaDot();
            TextView seasonsTv = new TextView(this);
            seasonsTv.setText(tvSeasonsCount + (tvSeasonsCount == 1 ? " Season" : " Seasons"));
            seasonsTv.setTextColor(0xFFC4C4D4);
            seasonsTv.setTextSize(13);
            metaContainer.addView(seasonsTv);
        }

        addMetaDot();
        addMetaBadge("4K");
    }

    private void addMetaDot() {
        TextView dot = new TextView(this);
        dot.setText("·");
        dot.setTextColor(0xFF7A7A90);
        dot.setTextSize(14);
        dot.setPadding(dpToPx(7), 0, dpToPx(7), 0);
        metaContainer.addView(dot);
    }

    private void addMetaBadge(String label) {
        TextView badge = new TextView(this);
        badge.setText(label);
        badge.setTextColor(0xFFEAEAF2);
        badge.setTextSize(11);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        badge.setBackgroundResource(R.drawable.meta_tag_bg);
        badge.setPadding(dpToPx(7), dpToPx(2), dpToPx(7), dpToPx(2));
        metaContainer.addView(badge);
    }

    private String formatRuntime(int mins) {
        int h = mins / 60;
        int m = mins % 60;
        if (h > 0 && m > 0) return h + "h " + m + "m";
        if (h > 0) return h + "h";
        return m + "m";
    }

    private void bindSynopsis(String text) {
        if (overviewView == null || overviewToggle == null) return;
        String safeText = (text != null && !text.trim().isEmpty()) ? text.trim() : "No description available.";
        overviewExpanded = false;
        overviewView.setMaxLines(3);
        overviewView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        overviewView.setText(safeText);
        overviewToggle.setText("More");
        overviewToggle.setVisibility(View.GONE);

        overviewView.post(() -> {
            android.text.Layout layout = overviewView.getLayout();
            boolean truncated = layout != null && layout.getLineCount() > 0
                    && layout.getEllipsisCount(layout.getLineCount() - 1) > 0;
            if (truncated) {
                overviewToggle.setVisibility(View.VISIBLE);
            }
        });

        View.OnClickListener toggleListener = v -> {
            if (overviewToggle.getVisibility() != View.VISIBLE && !overviewExpanded) return;
            overviewExpanded = !overviewExpanded;
            overviewView.setMaxLines(overviewExpanded ? Integer.MAX_VALUE : 3);
            overviewToggle.setText(overviewExpanded ? "Less" : "More");
        };
        overviewToggle.setOnClickListener(toggleListener);
        overviewView.setOnClickListener(toggleListener);
    }

    private void populateGenresFromNames(java.util.List<String> names) {
        if (genreChipsContainer == null || genreScroll == null) return;
        genreChipsContainer.removeAllViews();
        if (names == null || names.isEmpty()) {
            genreScroll.setVisibility(View.GONE);
            return;
        }
        genreScroll.setVisibility(View.VISIBLE);
        for (String name : names) {
            if (name == null || name.isEmpty()) continue;
            TextView chip = new TextView(this);
            chip.setText(name);
            chip.setTextColor(0xFFE0E0F0);
            chip.setTextSize(12);
            chip.setBackgroundResource(R.drawable.genre_chip_bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dpToPx(8));
            chip.setLayoutParams(lp);
            genreChipsContainer.addView(chip);
        }
    }

    private void applyGenresFromObjects(java.util.List<MovieDetails.Genre> genres) {
        if (genres == null || genres.isEmpty()) return;
        java.util.List<String> names = new java.util.ArrayList<>();
        for (MovieDetails.Genre g : genres) {
            if (g != null && g.name != null && !g.name.isEmpty()) {
                names.add(g.name);
            }
        }
        if (!names.isEmpty()) {
            populateGenresFromNames(names);
        }
    }

    private void loadMovieDetails() {
        tmdbService.getMovieDetails(media.id, ApiClient.getApiKey(this))
                .enqueue(new Callback<MovieDetails>() {
                    @Override
                    public void onResponse(Call<MovieDetails> call, Response<MovieDetails> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            MovieDetails d = response.body();
                            movieRuntime = d.runtime;
                            if (media.voteAverage <= 0 && d.voteAverage > 0) media.voteAverage = d.voteAverage;
                            if ((media.releaseDate == null || media.releaseDate.isEmpty()) && d.releaseDate != null) {
                                media.releaseDate = d.releaseDate;
                            }
                            if ((media.title == null || media.title.isEmpty()) && d.title != null) {
                                media.title = d.title;
                                TextView titleView = findViewById(R.id.title);
                                if (titleView != null) titleView.setText(media.getDisplayTitle());
                            }
                            if ((media.overview == null || media.overview.isEmpty()) && d.overview != null) {
                                media.overview = d.overview;
                                bindSynopsis(d.overview);
                            }
                            if (media.backdropPath == null && d.backdropPath != null) {
                                media.backdropPath = d.backdropPath;
                                ImageView backdrop = findViewById(R.id.backdrop);
                                if (backdrop != null && !isFinishing() && !isDestroyed()) {
                                    Glide.with(DetailActivity.this)
                                            .load("https://image.tmdb.org/t/p/w1280" + d.backdropPath)
                                            .into(backdrop);
                                }
                            }
                            renderMetaRow();
                            applyGenresFromObjects(d.genres);
                        }
                    }

                    @Override
                    public void onFailure(Call<MovieDetails> call, Throwable t) {}
                });
    }

    private void refreshDownloadStateUI() {
        ImageView btnDownload = findViewById(R.id.btn_download);
        if (btnDownload == null || media == null) return;
        
        String searchTitle = media.title != null ? media.title : media.name;
        if (!media.isTv() && searchTitle != null) {
            java.util.Map<String, String> downloadMeta = com.spytube.app.models.HiCineDownloadManager.INSTANCE.getCompletedDownloadMetaById(this, String.valueOf(media.id), media.isTv(), 0, 0, searchTitle);
            if (downloadMeta != null) {
                btnDownload.setImageResource(R.drawable.ic_delete);
                btnDownload.setColorFilter(0xFFFFFFFF); // white delete icon
                btnDownload.setBackground(getResources().getDrawable(R.drawable.glisse_pill_glass, getTheme()));
            } else {
                btnDownload.setImageResource(R.drawable.ic_download_arrow);
                btnDownload.setColorFilter(null);
                btnDownload.setBackground(getResources().getDrawable(R.drawable.glisse_pill_glass, getTheme()));
            }
        }
    }

    private void loadTitleLogo() {
        String type = media.isTv() ? "tv" : "movie";
        tmdbService.getMediaImages(type, media.id, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.ImagesResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.ImagesResponse> call,
                                           Response<com.spytube.app.models.ImagesResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null
                                && response.body().logos != null && !response.body().logos.isEmpty()) {
                            // Prefer English logo
                            String logoPath = null;
                            for (com.spytube.app.models.ImageItem logo : response.body().logos) {
                                if ("en".equals(logo.language)) {
                                    logoPath = logo.filePath;
                                    break;
                                }
                            }
                            if (logoPath == null) {
                                logoPath = response.body().logos.get(0).filePath;
                            }
                            ImageView titleLogo = findViewById(R.id.title_logo);
                            TextView titleText = findViewById(R.id.title);
                            if (titleLogo == null || logoPath == null) return;
                            // The logo replaces the text title visually; carry the
                            // title as its description so it never vanishes for
                            // screen readers
                            titleLogo.setContentDescription(media.getDisplayTitle());
                            // Keep text title visible until the logo drawable has finished loading
                            titleLogo.setVisibility(View.VISIBLE);
                            titleLogo.setAlpha(0f);
                            Glide.with(DetailActivity.this)
                                    .load("https://image.tmdb.org/t/p/w500" + logoPath)
                                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                                        @Override
                                        public boolean onLoadFailed(@androidx.annotation.Nullable com.bumptech.glide.load.engine.GlideException e,
                                                                    Object model,
                                                                    com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                                                    boolean isFirstResource) {
                                            titleLogo.post(() -> {
                                                titleLogo.setVisibility(View.GONE);
                                                if (titleText != null) titleText.setVisibility(View.VISIBLE);
                                            });
                                            return false;
                                        }

                                        @Override
                                        public boolean onResourceReady(android.graphics.drawable.Drawable resource,
                                                                       Object model,
                                                                       com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                                                       com.bumptech.glide.load.DataSource dataSource,
                                                                       boolean isFirstResource) {
                                            titleLogo.post(() -> {
                                                titleLogo.animate().alpha(1f).setDuration(350).start();
                                                if (titleText != null) titleText.setVisibility(View.GONE);
                                            });
                                            return false;
                                        }
                                    })
                                    .into(titleLogo);
                        }
                    }

                    @Override
                    public void onFailure(Call<com.spytube.app.models.ImagesResponse> call, Throwable t) {}
                });
    }

    private void loadSimilar() {
        String type = media.isTv() ? "tv" : "movie";
        tmdbService.getSimilar(type, media.id, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.TmdbResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.TmdbResponse> call,
                                           Response<com.spytube.app.models.TmdbResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null
                                && response.body().results != null && !response.body().results.isEmpty()) {
                            LinearLayout container = findViewById(R.id.similar_container);
                            container.setVisibility(View.VISIBLE);

                            androidx.recyclerview.widget.RecyclerView rv = findViewById(R.id.similar_recycler);
                            rv.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(
                                    DetailActivity.this, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false));

                            java.util.List<com.spytube.app.models.MediaItem> items = new java.util.ArrayList<>();
                            for (com.spytube.app.models.MediaItem item : response.body().results) {
                                if (item.posterPath != null) {
                                    items.add(item);
                                }
                            }
                            rv.setAdapter(new SimilarAdapter(items));
                        }
                    }

                    @Override
                    public void onFailure(Call<com.spytube.app.models.TmdbResponse> call, Throwable t) {}
                });
    }

    private void loadTrailer() {
        String type = media.isTv() ? "tv" : "movie";
        android.util.Log.d("DetailTrailer", "Loading videos for " + type + "/" + media.id);
        tmdbService.getVideos(type, media.id, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.VideosResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.VideosResponse> call,
                                           Response<com.spytube.app.models.VideosResponse> response) {
                        if (!response.isSuccessful() || response.body() == null
                                || response.body().results == null || response.body().results.isEmpty()) {
                            android.util.Log.d("DetailTrailer", "Videos API failed or empty. Trying search by title fallback.");
                            searchAndLoadTrailer(type);
                            return;
                        }
                        android.util.Log.d("DetailTrailer", "Got " + response.body().results.size() + " videos");
                        parseTrailerAndPlay(response.body().results);
                    }

                    @Override
                    public void onFailure(Call<com.spytube.app.models.VideosResponse> call, Throwable t) {
                        android.util.Log.e("DetailTrailer", "Videos API error", t);
                        searchAndLoadTrailer(type);
                    }
                });
    }

    private void searchAndLoadTrailer(String originalType) {
        String query = media.title != null ? media.title : media.name;
        if (query == null || query.isEmpty()) return;

        android.util.Log.d("DetailTrailer", "Searching TMDB for title: " + query);
        tmdbService.searchMulti(query, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.TmdbResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.TmdbResponse> call, Response<com.spytube.app.models.TmdbResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().results != null && !response.body().results.isEmpty()) {
                            int realId = response.body().results.get(0).id;
                            String realType = response.body().results.get(0).mediaType;
                            if (realType == null) realType = originalType;

                            android.util.Log.d("DetailTrailer", "Found real TMDB ID: " + realType + "/" + realId);
                            // Now fetch videos for the real TMDB ID
                            tmdbService.getVideos(realType, realId, ApiClient.getApiKey(DetailActivity.this))
                                    .enqueue(new Callback<com.spytube.app.models.VideosResponse>() {
                                        @Override
                                        public void onResponse(Call<com.spytube.app.models.VideosResponse> call, Response<com.spytube.app.models.VideosResponse> response) {
                                            if (response.isSuccessful() && response.body() != null && response.body().results != null) {
                                                parseTrailerAndPlay(response.body().results);
                                            }
                                        }
                                        @Override public void onFailure(Call<com.spytube.app.models.VideosResponse> call, Throwable t) {}
                                    });
                        } else {
                            android.util.Log.d("DetailTrailer", "Search fallback found no results for title: " + query);
                        }
                    }
                    @Override public void onFailure(Call<com.spytube.app.models.TmdbResponse> call, Throwable t) {}
                });
    }

    private void parseTrailerAndPlay(java.util.List<com.spytube.app.models.VideosResponse.Video> results) {
        String trailerKey = null;
        for (com.spytube.app.models.VideosResponse.Video v : results) {
            android.util.Log.d("DetailTrailer", "Video: " + v.name + " type=" + v.type + " site=" + v.site + " key=" + v.key);
            if ("YouTube".equals(v.site) && "Trailer".equals(v.type)) {
                if (v.official) { trailerKey = v.key; break; }
                if (trailerKey == null) trailerKey = v.key;
            }
        }
        // If no trailer, try Teaser
        if (trailerKey == null) {
            for (com.spytube.app.models.VideosResponse.Video v : results) {
                if ("YouTube".equals(v.site) && "Teaser".equals(v.type)) {
                    trailerKey = v.key;
                    break;
                }
            }
        }
        // Last resort: first YouTube video of any type
        if (trailerKey == null) {
            for (com.spytube.app.models.VideosResponse.Video v : results) {
                if ("YouTube".equals(v.site)) {
                    trailerKey = v.key;
                    break;
                }
            }
        }
        if (trailerKey == null) {
            android.util.Log.d("DetailTrailer", "No trailer found");
            return;
        }
        android.util.Log.d("DetailTrailer", "Playing trailer: " + trailerKey);
        playTrailerInWebView(trailerKey);
    }

    @android.annotation.SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void playTrailerInWebView(String youtubeKey) {
        trailerWebView = findViewById(R.id.trailer_webview);
        ImageView btnMute = findViewById(R.id.btn_mute);
        ImageView backdrop = findViewById(R.id.backdrop);
        if (trailerWebView == null) return;

        android.util.Log.d("DetailTrailer", "Setting up WebView for key: " + youtubeKey);

        // Critical: Desktop user agent allows autoplay (YouTube blocks mobile UA autoplay)
        android.webkit.WebSettings ws = trailerWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setDomStorageEnabled(true);
        ws.setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
        ws.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        trailerWebView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        // Keep WebView invisible behind the backdrop while buffering & waiting for YouTube chrome fadeout
        trailerWebView.setAlpha(0f);
        trailerWebView.setVisibility(View.VISIBLE);

        // JavaScript interface for callbacks from the player
        trailerWebView.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface
            public void onMuteState(boolean muted) {
                isMuted = muted;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || btnMute == null) return;
                    btnMute.setImageResource(isMuted
                            ? R.drawable.ic_volume_off
                            : R.drawable.ic_volume_on);
                });
            }

            @android.webkit.JavascriptInterface
            public void onPlayerReady() {
                android.util.Log.d("DetailTrailer", "YouTube clean trailer ready (isMuted=" + isMuted + ")");
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    trailerWebView.setVisibility(View.VISIBLE);
                    trailerWebView.animate().alpha(1f).setDuration(750).start();
                    if (backdrop != null) {
                        backdrop.animate().alpha(0f).setDuration(750).start();
                    }

                    if (btnMute != null) {
                        btnMute.setImageResource(isMuted
                                ? R.drawable.ic_volume_off
                                : R.drawable.ic_volume_on);
                        btnMute.setVisibility(View.VISIBLE);
                        btnMute.setAlpha(0f);
                        btnMute.animate().alpha(1f).setStartDelay(200).setDuration(400).start();
                    }
                });
            }

            @android.webkit.JavascriptInterface
            public void onPlayerError(int code) {
                android.util.Log.e("DetailTrailer", "YouTube player error: " + code);
                // Show backdrop as fallback on error
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (backdrop != null) backdrop.setAlpha(1f);
                    trailerWebView.setVisibility(View.GONE);
                });
            }
        }, "Android");

        trailerWebView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage msg) {
                android.util.Log.d("DetailTrailer", "JS: " + msg.message());
                return true;
            }
        });

        // Load HTML from assets, then inject via loadDataWithBaseURL so origin matches youtube.com
        try {
            java.io.InputStream is = getAssets().open("trailer_player.html");
            byte[] buffer = new byte[is.available()];
            is.read(buffer);
            is.close();
            String html = new String(buffer);
            // Inject the video ID directly into the HTML before loading
            html = html.replace("var videoId = '';", "var videoId = '" + youtubeKey + "';");
            trailerWebView.loadDataWithBaseURL("https://www.example.com", html, "text/html", "UTF-8", null);
            android.util.Log.d("DetailTrailer", "Loaded trailer HTML with baseURL example.com");
        } catch (Exception e) {
            android.util.Log.e("DetailTrailer", "Failed to load asset", e);
        }

        // Mute toggle
        btnMute.setOnClickListener(v -> {
            trailerWebView.evaluateJavascript("toggleMute()", result -> {
                if (result != null) {
                    isMuted = "true".equals(result.replace("\"", ""));
                    btnMute.setImageResource(isMuted
                            ? R.drawable.ic_volume_off
                            : R.drawable.ic_volume_on);
                }
            });
        });
    }

    private void loadCredits() {
        String type = media.isTv() ? "tv" : "movie";
        tmdbService.getCredits(type, media.id, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.CreditsResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.CreditsResponse> call, Response<com.spytube.app.models.CreditsResponse> response) {
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            displayCast(response.body().cast);
                        }
                    }

                    @Override
                    public void onFailure(Call<com.spytube.app.models.CreditsResponse> call, Throwable t) {
                        // Ignore error
                    }
                });
    }

    private void displayCast(java.util.List<com.spytube.app.models.CreditsResponse.CastMember> cast) {
        View castSection = findViewById(R.id.cast_section);
        androidx.recyclerview.widget.RecyclerView castRecycler = findViewById(R.id.cast_recycler);
        if (castRecycler == null || cast == null || cast.isEmpty()) {
            if (castSection != null) castSection.setVisibility(View.GONE);
            return;
        }
        if (castSection != null) castSection.setVisibility(View.VISIBLE);

        castRecycler.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(
                this, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false));
        castRecycler.setAdapter(new com.spytube.app.adapters.CastAdapter(this, cast));
    }

    private void loadSeasons() {
        // Fix: correctly passing tvId first then apiKey
        tmdbService.getTvDetails(media.id, ApiClient.getApiKey(this)).enqueue(new Callback<TvDetails>() {
            @Override
            public void onResponse(Call<TvDetails> call, Response<TvDetails> response) {
                if (isFinishing() || isDestroyed()) return;
                if (response.isSuccessful() && response.body() != null) {
                    displaySeasons(response.body());
                }
            }

            @Override
            public void onFailure(Call<TvDetails> call, Throwable t) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(DetailActivity.this, "Failed to load seasons", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void displaySeasons(TvDetails details) {
        if (media.voteAverage <= 0 && details.voteAverage > 0) media.voteAverage = details.voteAverage;
        if ((media.firstAirDate == null || media.firstAirDate.isEmpty()) && details.firstAirDate != null) {
            media.firstAirDate = details.firstAirDate;
        }
        if ((media.name == null || media.name.isEmpty()) && details.name != null) {
            media.name = details.name;
            TextView titleView = findViewById(R.id.title);
            if (titleView != null) titleView.setText(media.getDisplayTitle());
            ImageView titleLogoView = findViewById(R.id.title_logo);
            if (titleLogoView != null) {
                titleLogoView.setContentDescription(media.getDisplayTitle());
            }
        }
        if ((media.overview == null || media.overview.isEmpty()) && details.overview != null) {
            media.overview = details.overview;
            bindSynopsis(details.overview);
        }
        if (media.backdropPath == null && details.backdropPath != null) {
            media.backdropPath = details.backdropPath;
            ImageView backdrop = findViewById(R.id.backdrop);
            if (backdrop != null && !isFinishing() && !isDestroyed()) {
                Glide.with(DetailActivity.this)
                        .load("https://image.tmdb.org/t/p/w1280" + details.backdropPath)
                        .into(backdrop);
            }
        }
        applyGenresFromObjects(details.genres);

        if (details.seasons == null || details.seasons.isEmpty()) {
            tvSeasonsCount = details.numberOfSeasons;
            renderMetaRow();
            return;
        }

        // Filter out specials (season 0)
        java.util.List<TvDetails.Season> validSeasons = new java.util.ArrayList<>();
        for (TvDetails.Season s : details.seasons) {
            if (s.seasonNumber > 0) validSeasons.add(s);
        }
        if (validSeasons.isEmpty()) {
            tvSeasonsCount = details.numberOfSeasons;
            renderMetaRow();
            return;
        }

        tvSeasonsCount = details.numberOfSeasons > 0 ? details.numberOfSeasons : validSeasons.size();
        renderMetaRow();

        TextView dropdownText = findViewById(R.id.season_dropdown_text);
        View dropdown = findViewById(R.id.season_dropdown);

        // Set initial season
        selectedSeason = validSeasons.get(0).seasonNumber;
        dropdownText.setText("Season " + selectedSeason);
        loadSeasonEpisodes(selectedSeason);

        // iOS segmented control for up to five seasons; menu beyond that.
        LinearLayout segmented = findViewById(R.id.season_segmented);
        if (segmented != null && validSeasons.size() <= 5) {
            segmented.setVisibility(View.VISIBLE);
            dropdown.setVisibility(View.GONE);
            segmented.removeAllViews();
            for (TvDetails.Season s : validSeasons) {
                TextView seg = new TextView(this);
                seg.setText("S" + s.seasonNumber);
                seg.setTextSize(13);
                seg.setGravity(android.view.Gravity.CENTER);
                seg.setPadding(dpToPx(12), 0, dpToPx(12), 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
                seg.setLayoutParams(lp);
                seg.setTag(s.seasonNumber);
                seg.setOnClickListener(v -> {
                    int sn = (Integer) v.getTag();
                    selectedSeason = sn;
                    dropdownText.setText("Season " + sn);
                    loadSeasonEpisodes(sn);
                    for (int i = 0; i < segmented.getChildCount(); i++) {
                        TextView child = (TextView) segmented.getChildAt(i);
                        boolean active = (Integer) child.getTag() == sn;
                        child.setBackgroundResource(active ? R.drawable.segmented_selected : 0);
                        child.setTextColor(active ? 0xFFFFFFFF : 0xFF9A9AB2);
                        child.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                    }
                });
                boolean active = s.seasonNumber == selectedSeason;
                seg.setBackgroundResource(active ? R.drawable.segmented_selected : 0);
                seg.setTextColor(active ? 0xFFFFFFFF : 0xFF9A9AB2);
                seg.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                segmented.addView(seg);
            }
        }

        // Season dropdown popup
        dropdown.setOnClickListener(v -> {
            android.widget.PopupMenu popup = new android.widget.PopupMenu(
                    this, v, android.view.Gravity.END);
            for (TvDetails.Season s : validSeasons) {
                popup.getMenu().add(0, s.seasonNumber, s.seasonNumber,
                        s.name != null ? s.name : "Season " + s.seasonNumber);
            }
            popup.setOnMenuItemClickListener(item -> {
                int sn = item.getItemId();
                selectedSeason = sn;
                dropdownText.setText(item.getTitle());
                loadSeasonEpisodes(sn);
                return true;
            });

            // Style the popup with dark theme
            try {
                java.lang.reflect.Field mPopup = popup.getClass().getDeclaredField("mPopup");
                mPopup.setAccessible(true);
                Object menuPopupHelper = mPopup.get(popup);
                menuPopupHelper.getClass().getDeclaredMethod("setForceShowIcon", boolean.class)
                        .invoke(menuPopupHelper, false);
            } catch (Exception ignored) {}

            popup.show();
        });
    }

    private void loadSeasonEpisodes(int seasonNumber) {
        if (episodesContainer == null) return;
        final int generation = ++seasonLoadGeneration;
        episodesContainer.removeAllViews();

        // Show loading
        TextView loading = new TextView(this);
        loading.setText("Loading episodes...");
        loading.setTextColor(getResources().getColor(R.color.text_secondary, null));
        loading.setTextSize(14);
        loading.setPadding(0, dpToPx(24), 0, dpToPx(24));
        episodesContainer.addView(loading);

        tmdbService.getSeasonDetail(media.id, seasonNumber, ApiClient.getApiKey(this))
                .enqueue(new Callback<com.spytube.app.models.SeasonDetailResponse>() {
                    @Override
                    public void onResponse(Call<com.spytube.app.models.SeasonDetailResponse> call,
                                           Response<com.spytube.app.models.SeasonDetailResponse> response) {
                        if (generation != seasonLoadGeneration || isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null
                                && response.body().episodes != null) {
                            currentSeasonEpisodes = response.body().episodes;
                            displayEpisodesList(response.body().episodes);
                        } else {
                            displayEpisodesError(seasonNumber);
                        }
                    }

                    @Override
                    public void onFailure(Call<com.spytube.app.models.SeasonDetailResponse> call, Throwable t) {
                        if (generation != seasonLoadGeneration || isFinishing() || isDestroyed()) return;
                        displayEpisodesError(seasonNumber);
                    }
                });
    }

    /** Honest failure state: never fabricate episodes that may not exist. */
    private void displayEpisodesError(int seasonNumber) {
        if (episodesContainer == null || isFinishing() || isDestroyed()) return;
        episodesContainer.removeAllViews();

        TextView error = new TextView(this);
        error.setText("Couldn't load episodes");
        error.setTextColor(0xFFC4C4D4);
        error.setTextSize(15);
        error.setPadding(0, dpToPx(16), 0, dpToPx(8));
        episodesContainer.addView(error);

        android.widget.Button retry = new android.widget.Button(this);
        retry.setText("Retry");
        retry.setTextColor(0xFFFF5252);
        retry.setTextSize(14);
        retry.setAllCaps(false);
        retry.setMinHeight(dpToPx(48));
        retry.setBackgroundResource(R.drawable.dropdown_pill_bg);
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        retryLp.bottomMargin = dpToPx(16);
        retry.setLayoutParams(retryLp);
        retry.setOnClickListener(v -> loadSeasonEpisodes(seasonNumber));
        episodesContainer.addView(retry);
    }

    private void displayEpisodesList(java.util.List<com.spytube.app.models.SeasonDetailResponse.Episode> episodes) {
        if (episodesContainer == null) return;
        episodesContainer.removeAllViews();

        int dp4 = dpToPx(4);
        int dp8 = dpToPx(8);
        int dp10 = dpToPx(10);
        int dp12 = dpToPx(12);
        int dp14 = dpToPx(14);

        for (com.spytube.app.models.SeasonDetailResponse.Episode ep : episodes) {
            // Episode row container
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp10, 0, dp10);
            row.setClickable(true);
            row.setFocusable(true);

            // Ripple feedback on the entire row
            android.content.res.TypedArray ta = obtainStyledAttributes(
                    new int[]{android.R.attr.selectableItemBackground});
            row.setForeground(ta.getDrawable(0));
            ta.recycle();

            // Episode thumbnail frame (rounded 10dp, matches webapp .app-ep-thumb-wrap)
            android.widget.FrameLayout thumbFrame = new android.widget.FrameLayout(this);
            LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(dpToPx(136), dpToPx(76));
            thumbLp.setMarginEnd(dp14);
            thumbFrame.setLayoutParams(thumbLp);
            thumbFrame.setBackgroundColor(0xFF1A1A1F);
            thumbFrame.setClipToOutline(true);
            thumbFrame.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dpToPx(12));
                }
            });

            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (ep.stillPath != null) {
                Glide.with(this)
                        .load("https://image.tmdb.org/t/p/w300" + ep.stillPath)
                        .placeholder(new android.graphics.drawable.ColorDrawable(0xFF1A1A1F))
                        .into(thumb);
            } else {
                thumb.setBackgroundColor(0xFF1A1A1F);
                thumb.setImageDrawable(null);
            }
            thumbFrame.addView(thumb, new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

            // Subtle dark scrim so play button & runtime pill stand out cleanly
            View thumbScrim = new View(this);
            thumbScrim.setBackgroundResource(R.drawable.ep_thumb_scrim);
            thumbFrame.addView(thumbScrim, new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

            // Centered glass play indicator
            ImageView playIcon = new ImageView(this);
            playIcon.setImageResource(R.drawable.ic_play_arrow);
            playIcon.setBackgroundResource(R.drawable.btn_circle_glass);
            playIcon.setPadding(dpToPx(7), dpToPx(7), dpToPx(6), dpToPx(7));
            playIcon.setAlpha(0.9f);
            android.widget.FrameLayout.LayoutParams playLp = new android.widget.FrameLayout.LayoutParams(
                    dpToPx(28), dpToPx(28));
            playLp.gravity = android.view.Gravity.CENTER;
            thumbFrame.addView(playIcon, playLp);

            // Runtime glass badge in bottom-right of thumbnail (matches webapp .app-ep-badge-time)
            if (ep.runtime != null && ep.runtime > 0) {
                TextView runtimeBadge = new TextView(this);
                runtimeBadge.setText(ep.runtime + "m");
                runtimeBadge.setTextColor(0xFFFFFFFF);
                runtimeBadge.setTextSize(11);
                runtimeBadge.setTypeface(null, android.graphics.Typeface.BOLD);
                runtimeBadge.setBackgroundResource(R.drawable.glisse_rating_pill);
                runtimeBadge.setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2));
                android.widget.FrameLayout.LayoutParams rtLp = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
                rtLp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
                rtLp.setMargins(0, 0, dpToPx(5), dpToPx(5));
                thumbFrame.addView(runtimeBadge, rtLp);
            }

            row.addView(thumbFrame);

            // Text column
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
            textLp.weight = 1;
            textCol.setLayoutParams(textLp);

            // Episode label "E1 · title"
            TextView titleTv = new TextView(this);
            String epTitle = "E" + ep.episodeNumber;
            if (ep.name != null && !ep.name.isEmpty()) {
                epTitle += " · " + ep.name;
            }
            titleTv.setText(epTitle);
            titleTv.setTextColor(0xFFFFFFFF);
            titleTv.setTextSize(14);
            titleTv.setTypeface(null, android.graphics.Typeface.BOLD);
            titleTv.setMaxLines(1);
            titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(titleTv);

            // Overview (2 lines max)
            if (ep.overview != null && !ep.overview.isEmpty()) {
                TextView desc = new TextView(this);
                desc.setText(ep.overview);
                desc.setTextColor(0xFF9A9AB2);
                desc.setTextSize(12);
                desc.setMaxLines(2);
                desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
                desc.setLineSpacing(0, 1.32f);
                LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                descLp.topMargin = dp4;
                desc.setLayoutParams(descLp);
                textCol.addView(desc);
            }

            row.addView(textCol);
            ImageView dlBtn = new ImageView(this);
            String searchTitle = media.title != null ? media.title : media.name;
            final int dlEpNum = ep.episodeNumber;
            final String targetEpTitle = "S" + selectedSeason + " E" + dlEpNum + " • " + searchTitle;
            
            java.util.Map<String, String> epMeta = com.spytube.app.models.HiCineDownloadManager.INSTANCE.getCompletedDownloadMetaById(this, String.valueOf(media.id), true, selectedSeason, dlEpNum, targetEpTitle);
            boolean isDownloaded = (epMeta != null);
            
            if (isDownloaded) {
                dlBtn.setImageResource(R.drawable.ic_delete);
                dlBtn.setColorFilter(0xFFFFFFFF);
                dlBtn.setAlpha(0.72f);
            } else {
                dlBtn.setImageResource(R.drawable.ic_download_arrow);
                dlBtn.clearColorFilter();
                dlBtn.setAlpha(0.92f);
            }
            
            dlBtn.setPadding(dp12, dp12, dp12, dp12);
            dlBtn.setBackground(getResources().getDrawable(R.drawable.glisse_pill_glass, getTheme()));
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(dpToPx(48), dpToPx(48));
            dlLp.setMarginStart(dp8);
            dlBtn.setLayoutParams(dlLp);
            
            final String epStillPath = ep.stillPath;
            dlBtn.setOnClickListener(v -> {
                if (searchTitle == null) return;
                
                if (isDownloaded) {
                    new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog)
                        .setTitle("Delete Download")
                        .setMessage("Remove Episode " + dlEpNum + " from device?")
                        .setPositiveButton("Delete", (d, w) -> {
                            com.spytube.app.models.HiCineDownloadManager.INSTANCE.removeDownloadAndFile(this, Long.parseLong(epMeta.get("downloadId")));
                            Toast.makeText(this, "Episode removed", Toast.LENGTH_SHORT).show();
                            loadSeasons(); // Refresh lists
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                    return;
                }

                String epPoster = (epStillPath != null) ? "https://image.tmdb.org/t/p/w500" + epStillPath : 
                                  (media.posterPath != null) ? "https://image.tmdb.org/t/p/w500" + media.posterPath : null;
                searchAndDownload(searchTitle, String.valueOf(media.id), true, selectedSeason, dlEpNum, epPoster);
            });
            row.addView(dlBtn);

            // Click to play
            final int epNum = ep.episodeNumber;
            row.setOnClickListener(v -> {
                if (isDownloaded) {
                    String localUri = epMeta.get("localUri");
                    if (localUri != null) {
                        Intent intent = new Intent(this, PlayerActivity.class);
                        intent.putExtra("localUri", localUri);
                        intent.putExtra("media", media);
                        intent.putExtra("tmdbId", String.valueOf(media.id));
                        intent.putExtra("mediaId", String.valueOf(media.id));
                        intent.putExtra("title", searchTitle);
                        intent.putExtra("season", selectedSeason);
                        intent.putExtra("episode", epNum);
                        intent.putExtra("isTv", true);
                        if (currentSeasonEpisodes != null && !currentSeasonEpisodes.isEmpty()) {
                            intent.putExtra("episodes", new java.util.ArrayList<>(currentSeasonEpisodes));
                        }
                        startActivity(intent);
                        return;
                    }
                }
                selectedEpisode = epNum;
                playContent();
            });

            episodesContainer.addView(row);

            // Divider
            View divider = new View(this);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1));
            divLp.topMargin = 0;
            divider.setLayoutParams(divLp);
            divider.setBackgroundColor(0x15FFFFFF);
            episodesContainer.addView(divider);
        }
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    private void playContent() {
        String searchTitle = media.title != null ? media.title : media.name;
        String localUri = null;

        // 1. Check for local download override!
        if (searchTitle != null) {
            String checkTitle = searchTitle;
            if (media.isTv()) {
                checkTitle = "S" + selectedSeason + " E" + selectedEpisode + " • " + searchTitle;
            }
            java.util.Map<String, String> meta = com.spytube.app.models.HiCineDownloadManager.INSTANCE.getCompletedDownloadMetaById(this, String.valueOf(media.id), media.isTv(), selectedSeason, selectedEpisode, checkTitle);
            if (meta != null && meta.containsKey("localUri")) {
                localUri = meta.get("localUri");
            }
        }

        // 2. Add to watch history and launch unified player
        com.spytube.app.models.WatchHistoryManager.INSTANCE.addToHistory(this, media);

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("media", media);
        intent.putExtra("tmdbId", String.valueOf(media.id));
        intent.putExtra("mediaId", String.valueOf(media.id));
        intent.putExtra("season", selectedSeason);
        intent.putExtra("episode", selectedEpisode);
        intent.putExtra("title", searchTitle);
        intent.putExtra("isTv", media.isTv());
        if (currentSeasonEpisodes != null && !currentSeasonEpisodes.isEmpty()) {
            intent.putExtra("episodes", new java.util.ArrayList<>(currentSeasonEpisodes));
        }
        if (localUri != null) {
            intent.putExtra("localUri", localUri);
        }
        startActivity(intent);
    }

    private String httpGet(String urlStr) {
        try {
            java.net.URL url = new java.net.URL(urlStr);
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            if (conn.getResponseCode() == 200) {
                java.io.InputStream is = conn.getInputStream();
                String json = new java.util.Scanner(is).useDelimiter("\\A").next();
                is.close();
                conn.disconnect();
                return json;
            }
            conn.disconnect();
        } catch (Exception ignored) {}
        return null;
    }

    
    private android.app.Dialog downloadLoadingDialog = null;

    private void showDownloadLoadingDialog(String displayTitle) {
        if (isFinishing() || isDestroyed()) return;
        dismissDownloadLoadingDialog();

        try {
            downloadLoadingDialog = new android.app.Dialog(this);
            downloadLoadingDialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            downloadLoadingDialog.setContentView(R.layout.dialog_download_loading);

            if (downloadLoadingDialog.getWindow() != null) {
                downloadLoadingDialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
                );
                downloadLoadingDialog.getWindow().setDimAmount(0.65f);
            }

            TextView subTitleView = downloadLoadingDialog.findViewById(R.id.loading_subtitle);
            if (subTitleView != null && displayTitle != null) {
                subTitleView.setText(displayTitle);
            }

            TextView cancelBtn = downloadLoadingDialog.findViewById(R.id.btn_cancel_loading);
            if (cancelBtn != null) {
                cancelBtn.setOnClickListener(v -> dismissDownloadLoadingDialog());
            }

            downloadLoadingDialog.setCancelable(true);
            downloadLoadingDialog.setCanceledOnTouchOutside(false);
            downloadLoadingDialog.show();
        } catch (Exception ignored) {}
    }

    private void dismissDownloadLoadingDialog() {
        if (downloadLoadingDialog != null && downloadLoadingDialog.isShowing()) {
            try {
                downloadLoadingDialog.dismiss();
            } catch (Exception ignored) {}
        }
        downloadLoadingDialog = null;
    }

    private void searchAndDownload(String searchTitle, String tmdbId, boolean isTv, Integer season, Integer episode, String posterUrl) {
        String finalName = searchTitle;
        if (isTv && season != null && episode != null) {
            finalName = "S" + season + " E" + episode + " • " + searchTitle;
        }
        final String dialogTitle = finalName;

        runOnUiThread(() -> showDownloadLoadingDialog(dialogTitle));

        new Thread(() -> {
            try {
                java.util.List<com.spytube.app.models.HiCineDownloadLink> links =
                        com.spytube.app.models.HiCineDownloadManager.searchDownloadsBlocking(
                                searchTitle, tmdbId, isTv, season, episode,
                                this,
                                media != null ? media.getYear() : null
                        );

                runOnUiThread(this::dismissDownloadLoadingDialog);

                if (links.isEmpty()) {
                    String errorStr = com.spytube.app.api.FourKHDHubClient.INSTANCE.getLastError();
                    if (errorStr.isEmpty()) {
                        errorStr = "No download links available for this title.";
                    }
                    String finalError = errorStr;
                    runOnUiThread(() -> {
                        new android.app.AlertDialog.Builder(this)
                            .setTitle("No Downloads Found")
                            .setMessage(finalError)
                            .setPositiveButton("OK", null)
                            .show();
                    });
                    return;
                }

                // Sort by quality rank first (4K > 1080p > 720p), then by file size descending
                java.util.Collections.sort(links, (a, b) -> {
                    int qDiff = parseQualityRank(b.getQuality()) - parseQualityRank(a.getQuality());
                    if (qDiff != 0) {
                        return qDiff;
                    }
                    long sizeA = parseSizeToBytes(a.getSize());
                    long sizeB = parseSizeToBytes(b.getSize());
                    return Long.compare(sizeB, sizeA);
                });

                runOnUiThread(() -> showDownloadQualityPicker(dialogTitle, links, posterUrl, searchTitle, tmdbId, isTv, season, episode));

            } catch (Exception e) {
                runOnUiThread(this::dismissDownloadLoadingDialog);
                android.util.Log.e("Download", "Download search failed", e);
                runOnUiThread(() -> Toast.makeText(this, "Download search failed", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    
    private void showDownloadQualityPicker(
            String title,
            java.util.List<com.spytube.app.models.HiCineDownloadLink> links,
            String posterUrl,
            String searchTitle,
            String tmdbId,
            boolean isTv,
            Integer season,
            Integer episode
    ) {
        com.google.android.material.bottomsheet.BottomSheetDialog dialog = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        android.view.View view = getLayoutInflater().inflate(R.layout.dialog_quality_picker, null);
        dialog.setContentView(view);
        
        try {
            ((android.view.View) view.getParent()).setBackgroundColor(android.graphics.Color.TRANSPARENT);
        } catch (Exception ignored) {}

        TextView titleView = view.findViewById(R.id.dialog_title);

        LinearLayout container = view.findViewById(R.id.links_container);

        for (int i = 0; i < links.size(); i++) {
            com.spytube.app.models.HiCineDownloadLink link = links.get(i);
            
            android.view.View itemView = getLayoutInflater().inflate(R.layout.item_download_quality, container, false);
            
            TextView qualityText = itemView.findViewById(R.id.text_quality);
            TextView sizeText = itemView.findViewById(R.id.text_size);
            TextView descText = itemView.findViewById(R.id.text_desc);
            
            qualityText.setText(link.getQuality() != null ? link.getQuality() : "Unknown");
            if (link.getQuality() != null && (link.getQuality().contains("4K") || link.getQuality().contains("2160"))) {
                qualityText.setTextColor(android.graphics.Color.parseColor("#FFB74D"));
            }
            sizeText.setText(link.getSize() != null ? link.getSize() : "");
            
            String desc = link.getDescription();
            if (desc == null || desc.trim().isEmpty()) {
                desc = "BluRay • Hindi, English";
            } else {
                desc = desc.trim();
                String descLower = desc.toLowerCase();
                if (!descLower.contains("hindi") && !descLower.contains("english") && !descLower.contains("tamil") && !descLower.contains("telugu") && !descLower.contains("korean") && !descLower.contains("audio")) {
                    desc = desc + " • Hindi, English";
                }
            }
            descText.setText(desc);
            descText.setVisibility(android.view.View.VISIBLE);
            
            itemView.setOnClickListener(v -> {
                dialog.dismiss();
                Toast.makeText(this, "Starting download: " + link.getQuality(), Toast.LENGTH_SHORT).show();

                new Thread(() -> {
                    try {
                        com.spytube.app.models.HiCineDownloadManager.INSTANCE
                                .startDownloadBlocking(this, link, title, posterUrl, searchTitle, tmdbId, isTv, season != null ? season : 0, episode != null ? episode : 0);
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                    }
                }).start();
            });
            
            container.addView(itemView);
        }

        dialog.show();
    }

    private class SimilarAdapter extends androidx.recyclerview.widget.RecyclerView.Adapter<SimilarAdapter.VH> {
        private final java.util.List<com.spytube.app.models.MediaItem> items;

        SimilarAdapter(java.util.List<com.spytube.app.models.MediaItem> items) {
            this.items = items;
        }

        @Override
        public VH onCreateViewHolder(android.view.ViewGroup parent, int viewType) {
            android.content.Context ctx = parent.getContext();
            int cardW = dpToPx(114);
            int cardH = dpToPx(171);

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    cardW, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.setMarginEnd(dpToPx(10));
            card.setLayoutParams(cardLp);

            android.widget.FrameLayout posterFrame = new android.widget.FrameLayout(ctx);
            posterFrame.setLayoutParams(new LinearLayout.LayoutParams(cardW, cardH));
            posterFrame.setBackgroundColor(0xFF1A1A1F);
            posterFrame.setClipToOutline(true);
            posterFrame.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dpToPx(12));
                }
            });

            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            posterFrame.addView(iv, new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

            TextView ratingBadge = new TextView(ctx);
            ratingBadge.setTextSize(11);
            ratingBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            ratingBadge.setBackgroundResource(R.drawable.glisse_rating_pill);
            ratingBadge.setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2));
            android.widget.FrameLayout.LayoutParams badgeLp = new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
            badgeLp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            badgeLp.setMargins(dpToPx(6), dpToPx(6), 0, 0);
            posterFrame.addView(ratingBadge, badgeLp);

            card.addView(posterFrame);

            TextView titleTv = new TextView(ctx);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            titleLp.topMargin = dpToPx(6);
            titleTv.setLayoutParams(titleLp);
            titleTv.setTextColor(0xFFE5E5F0);
            titleTv.setTextSize(12);
            titleTv.setMaxLines(1);
            titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(titleTv);

            return new VH(card, iv, ratingBadge, titleTv);
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            com.spytube.app.models.MediaItem item = items.get(position);
            Glide.with(holder.iv.getContext())
                    .load("https://image.tmdb.org/t/p/w342" + item.posterPath)
                    .into(holder.iv);
            if (item.voteAverage > 0) {
                String txt = "★ " + item.getRating();
                android.text.SpannableString span = new android.text.SpannableString(txt);
                span.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFD54F),
                        0, 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                span.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF),
                        1, txt.length(), android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                holder.ratingBadge.setText(span);
                holder.ratingBadge.setVisibility(View.VISIBLE);
            } else {
                holder.ratingBadge.setVisibility(View.GONE);
            }
            holder.titleTv.setText(item.getDisplayTitle());
            holder.itemView.setOnClickListener(v -> {
                android.content.Intent intent = new android.content.Intent(DetailActivity.this, DetailActivity.class);
                intent.putExtra("media", item);
                startActivity(intent);
            });
        }

        @Override
        public int getItemCount() { return items.size(); }

        class VH extends androidx.recyclerview.widget.RecyclerView.ViewHolder {
            ImageView iv;
            TextView ratingBadge;
            TextView titleTv;
            VH(View root, ImageView iv, TextView ratingBadge, TextView titleTv) {
                super(root);
                this.iv = iv;
                this.ratingBadge = ratingBadge;
                this.titleTv = titleTv;
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (trailerWebView != null) {
            trailerWebView.evaluateJavascript("pauseVideo()", null);
            trailerWebView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (media != null) {
            refreshDownloadStateUI();
        }
        if (trailerWebView != null) {
            trailerWebView.onResume();
            trailerWebView.evaluateJavascript("playVideo()", null);
        }
    }

    @Override
    protected void onDestroy() {
        dismissDownloadLoadingDialog();
        if (trailerWebView != null) {
            trailerWebView.evaluateJavascript("pauseVideo()", null);
            trailerWebView.stopLoading();
            trailerWebView.loadUrl("about:blank");
            trailerWebView.destroy();
            trailerWebView = null;
        }
        super.onDestroy();
    }

    private static long parseSizeToBytes(String sizeStr) {
        if (sizeStr == null || sizeStr.isEmpty()) return 0;
        String clean = sizeStr.trim().toUpperCase();
        String numStr = clean.replaceAll("[^0-9.]", "");
        try {
            double value = Double.parseDouble(numStr);
            if (clean.contains("GB")) return (long) (value * 1024 * 1024 * 1024);
            if (clean.contains("MB")) return (long) (value * 1024 * 1024);
            if (clean.contains("KB")) return (long) (value * 1024);
            return (long) value;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parseQualityRank(String q) {
        if (q == null) return 0;
        String s = q.toLowerCase();
        if (s.contains("4k") || s.contains("2160")) return 2160;
        if (s.contains("1080")) return 1080;
        if (s.contains("720")) return 720;
        if (s.contains("480")) return 480;
        if (s.contains("360")) return 360;
        return 0;
    }
}
