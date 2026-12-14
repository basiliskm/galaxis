package gr.aueb.cf.galaxis.model.converter;

import gr.aueb.cf.galaxis.core.CodeListCache;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import jakarta.persistence.Converter;

@Converter
public class ExperienceLevelConverter extends CodeListEnumConverter<ExperienceLevel> {

    public ExperienceLevelConverter(CodeListCache cache) {
        super(cache, CodeLists.EXPERIENCE_LEVEL_ENUM);
    }
}
