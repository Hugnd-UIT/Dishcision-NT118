package com.example.dishcision.network;

import com.google.gson.annotations.SerializedName;

public class FoodDecideRequest {

    @SerializedName("mood")
    private String mood;

    @SerializedName("budget")
    private String budget;

    @SerializedName("companions")
    private int companions;

    @SerializedName("craving")
    private String craving;

    @SerializedName("foodPreference")
    private String foodPreference;

    @SerializedName("userLat")
    private Double userLat;

    @SerializedName("userLng")
    private Double userLng;

    @SerializedName("maxDistanceKm")
    private Double maxDistanceKm;

    public FoodDecideRequest(String mood, String budget, int companions, String craving) {
        this.mood = mood;
        this.budget = budget;
        this.companions = companions;
        this.craving = craving;
    }

    public FoodDecideRequest(String mood, String budget, int companions, String craving,
                             String foodPreference, Double userLat, Double userLng, Double maxDistanceKm) {
        this.mood = mood;
        this.budget = budget;
        this.companions = companions;
        this.craving = craving;
        this.foodPreference = foodPreference;
        this.userLat = userLat;
        this.userLng = userLng;
        this.maxDistanceKm = maxDistanceKm;
    }

    public String getMood() { return mood; }
    public String getBudget() { return budget; }
    public int getCompanions() { return companions; }
    public String getCraving() { return craving; }
    public String getFoodPreference() { return foodPreference; }
    public Double getUserLat() { return userLat; }
    public Double getUserLng() { return userLng; }
    public Double getMaxDistanceKm() { return maxDistanceKm; }
}

