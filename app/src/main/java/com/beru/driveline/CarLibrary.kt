package com.beru.driveline

/** Per-model car library: original vector silhouettes drawn in CarHeroView.
 *  Proportions (roof height, cabin position, wheelbase, stance) vary per model
 *  so each render reads as its own car. No bundled artwork. */
data class CarModel(
    val id: String, val brand: String, val model: String, val year: String,
    val body: String, val roofY: Float, val cabinRear: Float,
    val cabinFront: Float, val frontWheelX: Float, val baseY: Float,
    val aliases: String = ""
) {
    val label get() = if (year.isEmpty()) "$brand $model" else "$brand $model $year"
}

object CarLibrary {
    val MODELS: List<CarModel> = listOf(
        CarModel("alsvin","Changan","Alsvin","","sedan",0.2f,0.32f,0.66f,0.76f,0.8f),
        CarModel("alto_2019","Suzuki","Alto","2019","hatch",0.16f,0.2f,0.58f,0.72f,0.8f),
        CarModel("brv","Honda","BR-V","","mpv",0.12f,0.18f,0.64f,0.78f,0.79f),
        CarModel("city_2009","Honda","City","2009","sedan",0.19f,0.31f,0.65f,0.75f,0.8f),
        CarModel("city_2021","Honda","City","2021","sedan",0.18f,0.33f,0.67f,0.77f,0.8f),
        CarModel("civic_1992","Honda","Civic","1992","sedan",0.21f,0.3f,0.63f,0.74f,0.81f),
        CarModel("civic_1999","Honda","Civic","1999","sedan",0.2f,0.31f,0.64f,0.75f,0.8f),
        CarModel("civic_reborn","Honda","Civic Reborn","2006–2011","sedan",0.19f,0.34f,0.68f,0.77f,0.8f,
            aliases = "2006 2007 2008 2009 2010 2011 civic fd"),
        CarModel("civic_2012","Honda","Civic","2012","sedan",0.18f,0.33f,0.67f,0.76f,0.8f),
        CarModel("civic_2016","Honda","Civic","2016","sedan",0.17f,0.35f,0.69f,0.78f,0.8f),
        CarModel("civic_2022","Honda","Civic","2022","sedan",0.17f,0.34f,0.68f,0.78f,0.8f),
        CarModel("corolla_2008","Toyota","Corolla","2008","sedan",0.19f,0.31f,0.65f,0.76f,0.8f),
        CarModel("corolla_2014","Toyota","Corolla","2014","sedan",0.18f,0.32f,0.66f,0.77f,0.8f),
        CarModel("corolla_2017","Toyota","Corolla","2017","sedan",0.18f,0.33f,0.67f,0.77f,0.8f),
        CarModel("cultus_2000","Suzuki","Cultus","2000","hatch",0.18f,0.22f,0.58f,0.72f,0.8f),
        CarModel("cultus_2017","Suzuki","Cultus","2017","hatch",0.16f,0.21f,0.59f,0.73f,0.8f),
        CarModel("elantra_2021","Hyundai","Elantra","2021","sedan",0.17f,0.34f,0.68f,0.78f,0.8f),
        CarModel("fortuner_2021","Toyota","Fortuner","2021","suv",0.1f,0.16f,0.62f,0.79f,0.78f),
        CarModel("hilux_rocco","Toyota","Hilux Rocco","","pickup",0.12f,0.24f,0.52f,0.79f,0.78f),
        CarModel("hrv_2022","Honda","HR-V","2022","suv",0.13f,0.2f,0.64f,0.77f,0.79f),
        CarModel("landcruiser_300","Toyota","Land Cruiser 300","","suv",0.09f,0.15f,0.6f,0.8f,0.78f),
        CarModel("mg_hs","MG","HS","","suv",0.13f,0.2f,0.65f,0.78f,0.79f),
        CarModel("nwgn","Honda","N-WGN","","kei",0.12f,0.16f,0.56f,0.71f,0.8f),
        CarModel("premio","Toyota","Premio","","sedan",0.18f,0.31f,0.65f,0.76f,0.8f),
        CarModel("sonata_2021","Hyundai","Sonata","2021","sedan",0.16f,0.35f,0.69f,0.79f,0.8f),
        CarModel("sonata_2024","Hyundai","Sonata","2024","sedan",0.16f,0.35f,0.7f,0.79f,0.8f),
        CarModel("sportage_2019","Kia","Sportage","2019","suv",0.12f,0.19f,0.63f,0.78f,0.79f),
        CarModel("swift_2010","Suzuki","Swift","2010","hatch",0.17f,0.22f,0.59f,0.73f,0.8f),
        CarModel("swift_2022","Suzuki","Swift","2022","hatch",0.16f,0.22f,0.6f,0.74f,0.8f),
        CarModel("wagonr_2014","Suzuki","Wagon R","2014","kei",0.11f,0.17f,0.57f,0.72f,0.8f),
        CarModel("yaris_2020","Toyota","Yaris","2020","sedan",0.18f,0.32f,0.65f,0.75f,0.8f),
    )
    fun byId(id: String?): CarModel = MODELS.firstOrNull { it.id == id } ?: MODELS[7]
}
