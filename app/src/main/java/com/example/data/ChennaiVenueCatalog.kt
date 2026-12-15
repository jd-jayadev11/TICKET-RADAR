package com.example.data

import com.example.model.TheatreVenue

object ChennaiVenueCatalog {

    const val ALL_SCREENS_FILTER = "ALL SCREENS"

    val globalFormatFilters: List<String> = listOf(
        ALL_SCREENS_FILTER,
        "IMAX",
        "P[XL]",
        "DOLBY ATMOS",
        "4K LASER",
        "SATHYAM MAIN",
        "AUDI 3 3D",
        "3D"
    )

    fun defaultVenues(): List<TheatreVenue> = listOf(
        // 9 Verified PVR INOX Chennai Favorites (Palazzo & Sathyam selected by default)
        TheatreVenue(
            id = "pvr_pgra",
            name = "PVR Grand Galada Mall",
            area = "Pallavaram",
            bmsCode = "PGRA",
            districtCode = "CD1022276",
            tags = listOf("DTS:X", "DOLBY ATMOS", "3D"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pabc",
            name = "PVR Aerohub",
            area = "Meenambakkam",
            bmsCode = "PABC",
            districtCode = "CD1022289",
            tags = listOf("AUDI 3 3D", "DOLBY 7.1"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pgmv",
            name = "PVR Grand Mall",
            area = "Velachery",
            bmsCode = "PGMV",
            districtCode = "CD1022271",
            tags = listOf("2D", "3D"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pvpz",
            name = "PVR Palazzo",
            area = "Nexus Vijaya Mall",
            bmsCode = "PVPZ",
            districtCode = "CD1022274",
            tags = listOf("IMAX", "4K LASER"),
            isFavorite = true,
            isSelected = true
        ),
        TheatreVenue(
            id = "pvr_pvhc",
            name = "PVR Ampa Skywalk",
            area = "Aminjikarai",
            bmsCode = "PVHC",
            districtCode = "CD1022258",
            tags = listOf("2D", "3D"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pcan",
            name = "PVR VR Mall",
            area = "Anna Nagar",
            bmsCode = "PCAN",
            districtCode = "CD1022304",
            tags = listOf("P[XL]", "DOLBY ATMOS"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pves",
            name = "HDFC Millennia PVR Escape",
            area = "Express Avenue",
            bmsCode = "PVES",
            districtCode = "CD1022257",
            tags = listOf("BOUTIQUE", "3D"),
            isFavorite = true,
            isSelected = false
        ),
        TheatreVenue(
            id = "pvr_pvsr",
            name = "PVR Sathyam",
            area = "Royapettah",
            bmsCode = "PVSR",
            districtCode = "CD1022244",
            tags = listOf("SATHYAM MAIN", "SIX DEGREES", "SERENE"),
            isFavorite = true,
            isSelected = true
        ),
        TheatreVenue(
            id = "pvr_pvhr",
            name = "PVR Heritage RSL",
            area = "ECR",
            bmsCode = "PVHR",
            districtCode = "CD1022292",
            tags = listOf("BARCO 2K", "PLAY HOUSE"),
            isFavorite = true,
            isSelected = false
        ),

        // Major Non-PVR Chennai Cinemas (ALL CHENNAI VENUES)
        TheatreVenue(
            id = "chn_inlx",
            name = "INOX Luxe",
            area = "Phoenix Marketcity",
            bmsCode = "INLX",
            tags = listOf("IMAX", "4K"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_vetr",
            name = "Vettri Theatres",
            area = "Chromepet",
            bmsCode = "VETR",
            tags = listOf("4K RGB LASER", "RAKESH VOLT LED", "DOLBY ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_rohi",
            name = "Rohini Silver Screens",
            area = "Koyambedu",
            bmsCode = "ROHI",
            tags = listOf("ROHINI MAIN", "ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_agst",
            name = "AGS Cinemas",
            area = "T. Nagar",
            bmsCode = "AGST",
            tags = listOf("4K", "ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_agsm",
            name = "AGS Cinemas",
            area = "Maduravoyal",
            bmsCode = "AGSM",
            tags = listOf("BIGPIX", "ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_agsn",
            name = "AGS Cinemas",
            area = "Navalur",
            bmsCode = "AGSN",
            tags = listOf("4K"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_kmla",
            name = "Kamala Cinemas",
            area = "Vadapalani",
            bmsCode = "KMLA",
            tags = listOf("4K ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_devi",
            name = "Devi Cineplex",
            area = "Mount Road",
            bmsCode = "DEVI",
            tags = listOf("DEVI 70MM", "ATMOS"),
            isFavorite = false,
            isSelected = false
        ),
        TheatreVenue(
            id = "chn_maya",
            name = "Mayajaal Multiplex",
            area = "ECR",
            bmsCode = "MAYA",
            tags = listOf("4K", "ATMOS"),
            isFavorite = false,
            isSelected = false
        )
    )
}
