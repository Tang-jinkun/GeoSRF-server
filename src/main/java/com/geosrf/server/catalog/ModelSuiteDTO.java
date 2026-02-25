package com.geosrf.server.catalog;

/**
 * A lightweight representation of a model suite (provider group).
 * The suite {@code id} equals the provider string (e.g. "InVEST", "SWMM").
 */
public class ModelSuiteDTO {

    private String id;
    private String name;
    private String description;
    private String version;
    private int modelCount;

    public ModelSuiteDTO() {}

    public ModelSuiteDTO(String id, String name, String description, String version, int modelCount) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.version = version;
        this.modelCount = modelCount;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    public int getModelCount() { return modelCount; }
    public void setModelCount(int modelCount) { this.modelCount = modelCount; }
}
