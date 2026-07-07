package com.haynespro.assessment.mmt.service;

import java.util.List;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;

import com.haynespro.assessment.mmt.config.CacheConfiguration;
import com.haynespro.assessment.mmt.model.Make;
import com.haynespro.assessment.mmt.model.Model;
import com.haynespro.assessment.mmt.model.Type;
import com.haynespro.assessment.mmt.repository.MakeRepository;
import com.haynespro.assessment.mmt.repository.ModelRepository;
import com.haynespro.assessment.mmt.repository.TypeRepository;


@Service
public class IdentificationService {

    private final MakeRepository makeRepository;
    private final ModelRepository modelRepository;
    private final TypeRepository typeRepository;

    public IdentificationService(MakeRepository makeRepository,
                                 ModelRepository modelRepository,
                                 TypeRepository typeRepository) {
        this.makeRepository = makeRepository;
        this.modelRepository = modelRepository;
        this.typeRepository = typeRepository;
    }
    @Cacheable(value = CacheConfiguration.CACHE_MAKES, key = "'allMakes'")
    public List<Make> getAllMakes() {
        return makeRepository.findAll();
    }

    @Cacheable(value = CacheConfiguration.CACHE_MAKE, key = "#makeId")
    public Make getMakeById(int makeId) {
        return makeRepository.findById(makeId).orElseThrow();
    }


    @Cacheable(value = CacheConfiguration.CACHE_MODELS, key = "#makeId")
    public List<Model> getModelsByMakeId(int makeId) {
        return modelRepository.findAllByMakeId(makeId);
    }

    @Cacheable(value = CacheConfiguration.CACHE_MODEL, key = "#modelId")
    public Model getModelById(int modelId) {
        return modelRepository.findById(modelId).orElseThrow();
    }

    @Cacheable(value = CacheConfiguration.CACHE_TYPES, key = "#modelId")
    public List<Type> getTypesByModelId(int modelId) {
        return typeRepository.findAllByModelId(modelId);
    }

    @Cacheable(value = CacheConfiguration.CACHE_TYPE, key = "#typeId")
    public Type getTypeById(int typeId) {
        return typeRepository.findById(typeId).orElseThrow();
    }

    @Caching(evict = {
            @CacheEvict(value = CacheConfiguration.CACHE_MAKES,  allEntries = true),
            @CacheEvict(value = CacheConfiguration.CACHE_MAKE,   allEntries = true),
            @CacheEvict(value = CacheConfiguration.CACHE_MODELS, allEntries = true),
            @CacheEvict(value = CacheConfiguration.CACHE_MODEL,  allEntries = true),
            @CacheEvict(value = CacheConfiguration.CACHE_TYPES,  allEntries = true),
            @CacheEvict(value = CacheConfiguration.CACHE_TYPE,   allEntries = true)
    })
    public void evictAllCaches() {
        // Spring AOP handles the eviction via the annotations above.
    }
}
