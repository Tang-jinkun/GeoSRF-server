package com.geosrf.server.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Seeds the MongoDB invest_models collection from invest_models_schema.json
 * on application startup (skips if data already exists).
 */
@Component
public class InvestModelSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InvestModelSeeder.class);

    @Autowired
    private InvestModelCatalogRepository repository;

    // ── Model-level metadata ───────────────────────────────────────────────────

    private static final Map<String, String> MODEL_CATEGORIES = new LinkedHashMap<>();
    private static final Map<String, String> MODEL_DESCRIPTIONS = new LinkedHashMap<>();

    static {
        MODEL_CATEGORIES.put("Annual Water Yield",                "Water");
        MODEL_CATEGORIES.put("Carbon Storage and Sequestration",  "Carbon");
        MODEL_CATEGORIES.put("Coastal Blue Carbon",               "Carbon");
        MODEL_CATEGORIES.put("Coastal Blue Carbon Preprocessor",  "Carbon");
        MODEL_CATEGORIES.put("Coastal Vulnerability",             "Coastal");
        MODEL_CATEGORIES.put("Crop Production Percentile",        "Crop");
        MODEL_CATEGORIES.put("Crop Production Regression",        "Crop");
        MODEL_CATEGORIES.put("DelineateIt",                       "Hydrology");
        MODEL_CATEGORIES.put("Forest Carbon Edge Effect",         "Carbon");
        MODEL_CATEGORIES.put("Habitat Quality",                   "Habitat");
        MODEL_CATEGORIES.put("Habitat Risk Assessment",           "Habitat");
        MODEL_CATEGORIES.put("Nutrient Delivery Ratio",           "Water");
        MODEL_CATEGORIES.put("Sediment Delivery Ratio",           "Water");
        MODEL_CATEGORIES.put("Seasonal Water Yield",              "Water");
        MODEL_CATEGORIES.put("Scenic Quality",                    "Scenic");
        MODEL_CATEGORIES.put("Urban Cooling",                     "Urban");
        MODEL_CATEGORIES.put("Urban Flood Risk Mitigation",       "Urban");
        MODEL_CATEGORIES.put("Urban Stormwater Retention",        "Urban");
        MODEL_CATEGORIES.put("Urban Nature Access",               "Urban");
        MODEL_CATEGORIES.put("Wave Energy Production",            "Energy");
        MODEL_CATEGORIES.put("Wind Energy Production",            "Energy");

        MODEL_DESCRIPTIONS.put("Annual Water Yield",
                "Estimates the relative contributions of water from different parts of a watershed, " +
                "supporting assessment of land-use and climate-change impacts on water availability.");
        MODEL_DESCRIPTIONS.put("Carbon Storage and Sequestration",
                "Maps and quantifies carbon stored in forest biomass and soil, and estimates " +
                "carbon sequestration value under land-use change scenarios.");
        MODEL_DESCRIPTIONS.put("Coastal Blue Carbon",
                "Quantifies carbon storage and net sequestration in coastal blue-carbon ecosystems " +
                "(mangroves, saltmarshes, seagrasses) under different land-use change trajectories.");
        MODEL_DESCRIPTIONS.put("Coastal Blue Carbon Preprocessor",
                "Prepares and validates landcover transition data required as input to the " +
                "Coastal Blue Carbon model.");
        MODEL_DESCRIPTIONS.put("Coastal Vulnerability",
                "Assesses the relative vulnerability of coastal areas to erosion and inundation " +
                "from sea-level rise, storms, and waves based on geophysical and ecological factors.");
        MODEL_DESCRIPTIONS.put("Crop Production Percentile",
                "Estimates crop yields for a defined region by querying climate-bin yield tables " +
                "at user-specified production percentiles for a range of crops.");
        MODEL_DESCRIPTIONS.put("Crop Production Regression",
                "Estimates crop yield and nutrient content as a function of fertilizer application " +
                "rates using empirical regression models.");
        MODEL_DESCRIPTIONS.put("DelineateIt",
                "Delineates watershed and sub-watershed boundaries from a digital elevation model " +
                "and a set of user-defined outlet points, using D-8 flow routing.");
        MODEL_DESCRIPTIONS.put("Forest Carbon Edge Effect",
                "Estimates carbon storage in forest biomass while accounting for the degradation " +
                "of carbon densities near forest edges caused by fragmentation.");
        MODEL_DESCRIPTIONS.put("Habitat Quality",
                "Estimates the extent and degree of habitat degradation from human threats across " +
                "a landscape, providing a proxy for biodiversity.");
        MODEL_DESCRIPTIONS.put("Habitat Risk Assessment",
                "Evaluates the cumulative risk posed by multiple human stressors to marine and " +
                "estuarine habitats using exposure and consequence criteria.");
        MODEL_DESCRIPTIONS.put("Nutrient Delivery Ratio",
                "Estimates surface water nutrient (nitrogen and phosphorus) loading and its " +
                "delivery to streams, rivers, and lakes from a watershed.");
        MODEL_DESCRIPTIONS.put("Sediment Delivery Ratio",
                "Estimates soil erosion, sediment retention by natural vegetation, and the " +
                "delivery of eroded sediment to stream networks.");
        MODEL_DESCRIPTIONS.put("Seasonal Water Yield",
                "Estimates monthly contributions of rainfall, local recharge, and actual " +
                "evapotranspiration to seasonal water yield across a landscape.");
        MODEL_DESCRIPTIONS.put("Scenic Quality",
                "Quantifies the visual impact of features such as wind turbines or clear-cuts " +
                "on the scenic quality of viewed natural landscapes.");
        MODEL_DESCRIPTIONS.put("Urban Cooling",
                "Estimates the cooling effect of urban green spaces on ambient temperatures and " +
                "values the associated energy savings and heat-related mortality reduction.");
        MODEL_DESCRIPTIONS.put("Urban Flood Risk Mitigation",
                "Estimates direct runoff volume generated by storm events and the flood risk " +
                "reduction provided by permeable natural land cover in urban areas.");
        MODEL_DESCRIPTIONS.put("Urban Stormwater Retention",
                "Estimates the volume, value, and spatial distribution of stormwater retention " +
                "provided by urban green infrastructure.");
        MODEL_DESCRIPTIONS.put("Urban Nature Access",
                "Estimates the proportion of urban residents who have adequate access to " +
                "natural areas within walking or cycling distance.");
        MODEL_DESCRIPTIONS.put("Wave Energy Production",
                "Estimates the wave power resources and potential electricity production from " +
                "wave energy converter (WEC) devices sited in the ocean.");
        MODEL_DESCRIPTIONS.put("Wind Energy Production",
                "Estimates energy production and offset carbon emissions from onshore or " +
                "offshore wind turbine farms given wind data and device specifications.");
    }

    // ── Arg-level display names & descriptions ─────────────────────────────────

    private static final Map<String, String> ARG_DISPLAY = new LinkedHashMap<>();
    private static final Map<String, String> ARG_DESC    = new LinkedHashMap<>();

    static {
        // display names
        ARG_DISPLAY.put("workspace_dir",                   "Workspace Directory");
        ARG_DISPLAY.put("results_suffix",                  "Results Suffix");
        ARG_DISPLAY.put("n_workers",                       "Number of Workers");
        ARG_DISPLAY.put("lulc_path",                       "Land Use / Land Cover Raster");
        ARG_DISPLAY.put("precipitation_path",              "Precipitation Raster");
        ARG_DISPLAY.put("eto_path",                        "Reference Evapotranspiration Raster");
        ARG_DISPLAY.put("pawc_path",                       "Plant Available Water Content");
        ARG_DISPLAY.put("depth_to_root_rest_layer_path",   "Depth to Root Restricting Layer");
        ARG_DISPLAY.put("watersheds_path",                 "Watersheds Vector");
        ARG_DISPLAY.put("biophysical_table_path",          "Biophysical Table (CSV)");
        ARG_DISPLAY.put("seasonality_constant",            "Seasonality Constant (Z)");
        ARG_DISPLAY.put("lulc_bas_path",                   "Baseline Land Use / Land Cover");
        ARG_DISPLAY.put("carbon_pools_path",               "Carbon Pools Table (CSV)");
        ARG_DISPLAY.put("landcover_snapshot_csv",          "Landcover Snapshot CSV");
        ARG_DISPLAY.put("analysis_year",                   "Analysis Year");
        ARG_DISPLAY.put("landcover_transitions_table",     "Landcover Transitions Table");
        ARG_DISPLAY.put("lulc_lookup_table_path",          "LULC Lookup Table (CSV)");
        ARG_DISPLAY.put("landcover_csv_path",              "Landcover Snapshots CSV");
        ARG_DISPLAY.put("aoi_vector_path",                 "Area of Interest (AOI) Vector");
        ARG_DISPLAY.put("landmass_vector_path",            "Global Landmass Vector");
        ARG_DISPLAY.put("bathymetry_raster_path",          "Bathymetry Raster");
        ARG_DISPLAY.put("dem_path",                        "Digital Elevation Model (DEM)");
        ARG_DISPLAY.put("habitat_table_path",              "Habitat Table (CSV)");
        ARG_DISPLAY.put("landcover_raster_path",           "Land Cover Raster");
        ARG_DISPLAY.put("landcover_to_crop_table_path",    "Landcover-to-Crop Table (CSV)");
        ARG_DISPLAY.put("percentile_yield_csv_table",      "Percentile Yield Table (CSV)");
        ARG_DISPLAY.put("climate_bin_raster_table",        "Climate Bin Raster Table");
        ARG_DISPLAY.put("observed_yield_raster_table",     "Observed Yield Raster Table");
        ARG_DISPLAY.put("fertilization_rate_table_path",   "Fertilization Rate Table (CSV)");
        ARG_DISPLAY.put("regression_yield_csv_table",      "Regression Yield Table (CSV)");
        ARG_DISPLAY.put("outlet_vector_path",              "Outlets Vector");
        ARG_DISPLAY.put("flow_threshold",                  "Flow Threshold (cells)");
        ARG_DISPLAY.put("lulc_raster_path",                "Land Use / Land Cover Raster");
        ARG_DISPLAY.put("lulc_cur_path",                   "Current Land Use / Land Cover");
        ARG_DISPLAY.put("threats_table_path",              "Threat Sources Table (CSV)");
        ARG_DISPLAY.put("sensitivity_table_path",          "Habitat Sensitivity Table (CSV)");
        ARG_DISPLAY.put("exposure_csv_path",               "Exposure Criteria CSV");
        ARG_DISPLAY.put("consequence_csv_path",            "Consequence Criteria CSV");
        ARG_DISPLAY.put("ecosystems_vector_path",          "Ecosystems Vector");
        ARG_DISPLAY.put("stressors_vector_path",           "Stressors Vector");
        ARG_DISPLAY.put("erosivity_path",                  "Rainfall Erosivity (R-factor) Raster");
        ARG_DISPLAY.put("erodibility_path",                "Soil Erodibility (K-factor) Raster");
        ARG_DISPLAY.put("monthly_precip_path",             "Monthly Precipitation Rasters");
        ARG_DISPLAY.put("monthly_eto_path",                "Monthly Reference ETO Rasters");
        ARG_DISPLAY.put("aoi_path",                        "Area of Interest (AOI)");
        ARG_DISPLAY.put("ref_eto_raster_path",             "Reference Evapotranspiration Raster");
        ARG_DISPLAY.put("soil_group_path",                 "Hydrologic Soil Group Raster");
        ARG_DISPLAY.put("population_raster_path",          "Population Raster");
        ARG_DISPLAY.put("wave_data_path",                  "Wave Data Directory");
        ARG_DISPLAY.put("wind_data_path",                  "Wind Data File");

        // descriptions
        ARG_DESC.put("workspace_dir",                  "Path to the output directory where all model results will be written.");
        ARG_DESC.put("results_suffix",                 "Optional text suffix appended to all output file names.");
        ARG_DESC.put("n_workers",                      "Number of parallel worker processes to use for computation.");
        ARG_DESC.put("lulc_path",                      "Raster of land use / land cover classes aligned to the study area.");
        ARG_DESC.put("precipitation_path",             "Raster of average annual precipitation (mm) aligned to the watershed.");
        ARG_DESC.put("eto_path",                       "Raster of mean annual reference evapotranspiration (mm).");
        ARG_DESC.put("pawc_path",                      "Raster of plant available water content (fraction 0–1).");
        ARG_DESC.put("depth_to_root_rest_layer_path",  "Raster of depth to the root restricting layer (mm).");
        ARG_DESC.put("watersheds_path",                "Vector of watershed or sub-watershed polygon boundaries.");
        ARG_DESC.put("biophysical_table_path",         "CSV table mapping LULC codes to biophysical coefficients.");
        ARG_DESC.put("seasonality_constant",           "Zhang seasonality constant (Z) controlling seasonal distribution of precipitation.");
        ARG_DESC.put("lulc_bas_path",                  "Baseline land use / land cover raster for carbon comparison.");
        ARG_DESC.put("carbon_pools_path",              "CSV table of carbon pool values (above/below-ground biomass, soil, dead matter) per LULC class.");
        ARG_DESC.put("landcover_snapshot_csv",         "CSV listing paths to landcover rasters for multiple time snapshots.");
        ARG_DESC.put("analysis_year",                  "Year at which carbon stocks are evaluated.");
        ARG_DESC.put("landcover_transitions_table",    "CSV defining carbon stock changes for each landcover transition pair.");
        ARG_DESC.put("lulc_lookup_table_path",         "CSV lookup table mapping LULC codes to coastal carbon habitat types.");
        ARG_DESC.put("landcover_csv_path",             "CSV listing paths to landcover rasters across multiple time snapshots.");
        ARG_DESC.put("aoi_vector_path",                "Vector polygon defining the study area of interest.");
        ARG_DESC.put("landmass_vector_path",           "Global or regional landmass shoreline vector.");
        ARG_DESC.put("bathymetry_raster_path",         "Raster of ocean bathymetry depths (negative values, m).");
        ARG_DESC.put("dem_path",                       "Digital elevation model raster (m above sea level).");
        ARG_DESC.put("habitat_table_path",             "CSV table describing habitat types and their coastal protective properties.");
        ARG_DESC.put("landcover_raster_path",          "Raster of land cover classes used to identify crop areas.");
        ARG_DESC.put("landcover_to_crop_table_path",   "CSV table mapping land cover codes to crop names and GAEZ climate bins.");
        ARG_DESC.put("percentile_yield_csv_table",     "Directory or CSV of modelled yield at climate-bin percentiles per crop.");
        ARG_DESC.put("climate_bin_raster_table",       "Directory of per-crop climate bin rasters from GAEZ.");
        ARG_DESC.put("observed_yield_raster_table",    "Directory of per-crop observed yield rasters for calibration.");
        ARG_DESC.put("fertilization_rate_table_path",  "CSV table of fertilizer application rates (kg/ha) per crop and scenario.");
        ARG_DESC.put("regression_yield_csv_table",     "Directory of per-crop regression yield tables.");
        ARG_DESC.put("outlet_vector_path",             "Vector of outlet points from which watersheds are delineated.");
        ARG_DESC.put("flow_threshold",                 "Minimum number of upstream cells before a cell is classified as a stream.");
        ARG_DESC.put("lulc_raster_path",               "Raster of land use / land cover classes.");
        ARG_DESC.put("lulc_cur_path",                  "Current land use / land cover raster for habitat quality assessment.");
        ARG_DESC.put("threats_table_path",             "CSV table defining threat layers, distances, and decay functions.");
        ARG_DESC.put("sensitivity_table_path",         "CSV table of habitat sensitivity to each threat source per LULC class.");
        ARG_DESC.put("exposure_csv_path",              "CSV describing stressor exposure criteria and ratings.");
        ARG_DESC.put("consequence_csv_path",           "CSV describing habitat consequence criteria and ratings.");
        ARG_DESC.put("ecosystems_vector_path",         "Vector of habitat/ecosystem polygons to assess.");
        ARG_DESC.put("stressors_vector_path",          "Vector of human stressor activity polygons.");
        ARG_DESC.put("erosivity_path",                 "Raster of rainfall erosivity factor (R) from the RUSLE equation.");
        ARG_DESC.put("erodibility_path",               "Raster of soil erodibility factor (K) from the RUSLE equation.");
        ARG_DESC.put("monthly_precip_path",            "Directory of 12 monthly precipitation rasters (Jan–Dec).");
        ARG_DESC.put("monthly_eto_path",               "Directory of 12 monthly reference evapotranspiration rasters (Jan–Dec).");
        ARG_DESC.put("aoi_path",                       "Vector polygon defining the area of interest for the scenic quality analysis.");
        ARG_DESC.put("ref_eto_raster_path",            "Raster of reference evapotranspiration (mm/day) for cooling estimation.");
        ARG_DESC.put("soil_group_path",                "Raster of NRCS hydrologic soil groups (A, B, C, D).");
        ARG_DESC.put("population_raster_path",         "Raster of population counts or density per grid cell.");
        ARG_DESC.put("wave_data_path",                 "Directory containing wave energy resource data files.");
        ARG_DESC.put("wind_data_path",                 "Path to the wind data point file (with time series or Weibull parameters).");
    }

    // ──────────────────────────────────────────────────────────────────────────

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (repository.count() > 0) {
            log.info("InVEST model catalog already seeded ({} models). Skipping.", repository.count());
            return;
        }

        log.info("Seeding InVEST model catalog from schema...");
        ObjectMapper mapper = new ObjectMapper();
        ClassPathResource resource = new ClassPathResource("invest_models_schema.json");
        JsonNode root = mapper.readTree(resource.getInputStream());
        JsonNode allOf = root.get("allOf");

        List<InvestModelDocument> docs = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (JsonNode rule : allOf) {
            String modelName = rule
                    .path("if").path("properties").path("model_name").path("const").asText();
            if (modelName.isEmpty()) continue;

            JsonNode argsSchema = rule.path("then").path("properties").path("args");
            JsonNode requiredNode = argsSchema.path("required");
            JsonNode propertiesNode = argsSchema.path("properties");

            Set<String> requiredSet = new HashSet<>();
            for (JsonNode r : requiredNode) requiredSet.add(r.asText());

            List<InvestModelArg> parameters = new ArrayList<>();
            propertiesNode.fields().forEachRemaining(entry -> {
                String argName = entry.getKey();
                JsonNode argDef = entry.getValue();

                InvestModelArg arg = new InvestModelArg();
                arg.setId(argName);
                arg.setName(argName);
                arg.setDisplayName(ARG_DISPLAY.getOrDefault(argName, toTitleCase(argName)));
                arg.setDescription(ARG_DESC.getOrDefault(argName, ""));
                arg.setType(argDef.path("type").asText("string"));
                arg.setRequired(requiredSet.contains(argName));
                if (!arg.isRequired() && argName.equals("results_suffix")) {
                    arg.setDefaultValue("");
                }
                parameters.add(arg);
            });

            // Sort: required first, then optional
            parameters.sort(Comparator
                    .comparing((InvestModelArg a) -> a.isRequired() ? 0 : 1)
                    .thenComparing(InvestModelArg::getName));

            InvestModelDocument doc = new InvestModelDocument();
            doc.setId(toSlug(modelName));
            doc.setName(modelName);
            doc.setDescription(MODEL_DESCRIPTIONS.getOrDefault(modelName, ""));
            doc.setCategory(MODEL_CATEGORIES.getOrDefault(modelName, "General"));
            doc.setVersion("3.14.2");
            doc.setProvider("InVEST");
            doc.setParameters(parameters);
            doc.setCreatedAt(now);
            doc.setUpdatedAt(now);

            docs.add(doc);
        }

        repository.saveAll(docs);
        log.info("Successfully seeded {} InVEST models into MongoDB.", docs.size());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static String toSlug(String name) {
        return name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static String toTitleCase(String snake) {
        return Arrays.stream(snake.split("_"))
                .filter(p -> !p.isEmpty())
                .map(p -> Character.toUpperCase(p.charAt(0)) + p.substring(1))
                .collect(Collectors.joining(" "));
    }
}
