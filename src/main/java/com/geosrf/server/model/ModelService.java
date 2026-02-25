package com.geosrf.server.model;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ModelService {

    @Autowired
    private ModelRepository modelRepository;

    public List<Model> getAllModels() {
        return modelRepository.findAll();
    }

    public Optional<Model> getModelById(UUID id) {
        return modelRepository.findById(id);
    }

    @Transactional
    public Model createModel(Model model) {
        if (model.getParameters() != null) {
            for (ModelParameter param : model.getParameters()) {
                param.setModel(model);
            }
        }
        return modelRepository.save(model);
    }

    @Transactional
    public Model updateModel(UUID id, Model modelDetails) {
        return modelRepository.findById(id).map(model -> {
            model.setName(modelDetails.getName());
            model.setDescription(modelDetails.getDescription());
            model.setCategory(modelDetails.getCategory());
            model.setVersion(modelDetails.getVersion());
            model.setProvider(modelDetails.getProvider());
            
            // Handle parameters update logic if needed
            // For simplicity, we might clear and re-add, or update individually
            // Here we just save the main fields for now to avoid complexity in this step
            
            return modelRepository.save(model);
        }).orElseThrow(() -> new RuntimeException("Model not found with id " + id));
    }

    public void deleteModel(UUID id) {
        modelRepository.deleteById(id);
    }
}
