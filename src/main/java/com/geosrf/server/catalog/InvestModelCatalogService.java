package com.geosrf.server.catalog;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class InvestModelCatalogService {

    @Autowired
    private InvestModelCatalogRepository repository;

    public List<InvestModelDocument> getAllModels() {
        return repository.findAll();
    }

    public Optional<InvestModelDocument> getModelById(String id) {
        return repository.findById(id);
    }

    public long count() {
        return repository.count();
    }

    /**
     * Returns one ModelSuiteDTO per distinct provider, sorted by name.
     * The suite version is taken from the first model in each group.
     */
    public List<ModelSuiteDTO> getModelSuites() {
        List<InvestModelDocument> all = repository.findAll();
        Map<String, List<InvestModelDocument>> byProvider = all.stream()
                .collect(Collectors.groupingBy(m -> m.getProvider() != null ? m.getProvider() : "Unknown"));

        return byProvider.entrySet().stream()
                .map(e -> {
                    String provider = e.getKey();
                    List<InvestModelDocument> models = e.getValue();
                    String version = models.stream()
                            .map(InvestModelDocument::getVersion)
                            .filter(v -> v != null && !v.isBlank())
                            .findFirst()
                            .orElse("");
                    String description = "Models provided by " + provider;
                    return new ModelSuiteDTO(provider, provider, description, version, models.size());
                })
                .sorted(Comparator.comparing(ModelSuiteDTO::getName))
                .collect(Collectors.toList());
    }

    public List<InvestModelDocument> getModelsByProvider(String provider) {
        return repository.findByProvider(provider);
    }
}
