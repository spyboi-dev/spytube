package com.spytube.app.models;

import com.google.gson.annotations.SerializedName;
import java.io.Serializable;
import java.util.List;

public class SeasonDetailResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    @SerializedName("episodes")
    public List<Episode> episodes;

    public static class Episode implements Serializable {
        private static final long serialVersionUID = 1L;

        @SerializedName("episode_number")
        public int episodeNumber;

        @SerializedName("name")
        public String name;

        @SerializedName("overview")
        public String overview;

        @SerializedName("still_path")
        public String stillPath;

        @SerializedName("runtime")
        public Integer runtime;
    }
}
