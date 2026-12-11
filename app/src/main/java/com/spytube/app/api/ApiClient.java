package com.spytube.app.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Cache;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class ApiClient {
    private static final String TMDB_BASE_URL = "https://api.themoviedb.org/3/";
    private static final String PREFS_NAME = "SPYTubePrefs";
    private static final String KEY_API_KEY = "tmdb_api_key";
    private static final long HTTP_CACHE_BYTES = 10L * 1024L * 1024L; // 10 MB

    private static final String DEFAULT_API_KEY = "5a4235e50596bd715288dd2ccecc5082";
    private static Retrofit tmdbRetrofit = null;
    private static String cachedApiKey = null;
    private static volatile Context appContext = null;

    public static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/";

    /** Stores the application context used for the HTTP cache and debug detection. */
    public static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    private static Context resolveContext(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
            return appContext;
        }
        return appContext;
    }

    /**
     * True only for debuggable (debug) builds. BuildConfig generation is not
     * enabled in this module, so the ApplicationInfo flag is the source of
     * truth; with no context known we assume release (logging stays off).
     */
    private static boolean isDebuggableBuild() {
        Context ctx = appContext;
        if (ctx == null) return false;
        return (ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    public static void saveApiKey(Context context, String apiKey) {
        Context ctx = resolveContext(context);
        if (ctx == null) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_API_KEY, apiKey).apply();
        cachedApiKey = apiKey;
        tmdbRetrofit = null;
    }

    public static String getApiKey(Context context) {
        if (cachedApiKey != null && !cachedApiKey.isEmpty()) {
            return cachedApiKey;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        cachedApiKey = prefs.getString(KEY_API_KEY, DEFAULT_API_KEY);
        return cachedApiKey;
    }

    public static boolean hasApiKey(Context context) {
        return true;
    }

    public static Retrofit getTmdbClient() {
        if (tmdbRetrofit == null) {
            synchronized (ApiClient.class) {
                if (tmdbRetrofit == null) {
                    // BASIC logging prints request lines, and TMDB keys ride in
                    // the query string: debug builds only, never release.
                    HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
                    logging.setLevel(isDebuggableBuild()
                            ? HttpLoggingInterceptor.Level.BASIC
                            : HttpLoggingInterceptor.Level.NONE);

                    OkHttpClient.Builder builder = DohTunnel.INSTANCE.getClient().newBuilder()
                            .addInterceptor(new RetryInterceptor(3))
                            .addInterceptor(logging);

                    Context ctx = appContext;
                    if (ctx != null) {
                        try {
                            File cacheDir = new File(ctx.getCacheDir(), "http_cache");
                            builder.cache(new Cache(cacheDir, HTTP_CACHE_BYTES));
                        } catch (Exception ignored) {
                            // Cache is an optimization; never fail client creation for it.
                        }
                    }

                    tmdbRetrofit = new Retrofit.Builder()
                            .baseUrl(TMDB_BASE_URL)
                            .client(builder.build())
                            .addConverterFactory(GsonConverterFactory.create())
                            .build();
                }
            }
        }
        return tmdbRetrofit;
    }

    public static TmdbService getTmdbService() {
        return getTmdbClient().create(TmdbService.class);
    }

    public static String getImageUrl(String path, String size) {
        if (path == null || path.isEmpty()) return null;
        return TMDB_IMAGE_BASE + size + path;
    }

    public static String getPosterUrl(String path) {
        return getImageUrl(path, "w500");
    }

    public static String getBackdropUrl(String path) {
        return getImageUrl(path, "w1280");
    }

    public static String getProfileUrl(String path) {
        return getImageUrl(path, "w185");
    }

    private static class RetryInterceptor implements Interceptor {
        private final int maxRetries;

        RetryInterceptor(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        @Override
        public Response intercept(Chain chain) throws IOException {
            Request request = chain.request();
            IOException lastException = null;

            for (int attempt = 0; attempt <= maxRetries; attempt++) {
                try {
                    Response response = chain.proceed(request);
                    if (response.isSuccessful() || attempt >= maxRetries) {
                        return response;
                    }
                    if (response.code() >= 500) {
                        response.close();
                        try { Thread.sleep(500L * (attempt + 1)); } catch (InterruptedException ignored) {}
                        continue;
                    }
                    return response;
                } catch (IOException e) {
                    lastException = e;
                    if (attempt < maxRetries) {
                        try { Thread.sleep(500L * (attempt + 1)); } catch (InterruptedException ignored) {}
                    }
                }
            }
            throw lastException != null ? lastException : new IOException("Request failed after retries");
        }
    }
}
