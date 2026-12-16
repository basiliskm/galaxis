package gr.aueb.cf.galaxis.model.converter;

import gr.aueb.cf.galaxis.core.CodeListCache;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Language;
import jakarta.persistence.Converter;

@Converter
public class LanguageConverter extends CodeListEnumConverter<Language> {

    public LanguageConverter(CodeListCache cache) {
        super(cache, CodeLists.LANGUAGE_ENUM);
    }
}
