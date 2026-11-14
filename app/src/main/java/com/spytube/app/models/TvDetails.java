package com.spytube.app.models;

import com.google.gson.annotations.SerializedName;
import java.util.List;

public class TvDetails {
    @SerializedName("id")
    public int id;

    @SerializedName("name")
    public String name;

    @SerializedName("overview")
    public String overview;

    @SerializedName("first_air_date")
    public String firstAirDate;

    @SerializedName("backdrop_path")
    public String backdropPath;

    @SerializedName("poster_path")
    public String posterPath;

    @SerializedName("vote_average")
    public double voteAverage;

    @SerializedName("number_of_seasons")
    public int numberOfSeasons;

    @SerializedName("genres")
    public List<MovieDetails.Genre> genres;

    @SerializedName("seasons")
    public List<Season> seasons;

    public static class Season {
        @SerializedName("season_number")
        public int seasonNumber;

        @SerializedName("episode_count")
        public int episodeCount;

        @SerializedName("name")
        public String name;
    }
}
