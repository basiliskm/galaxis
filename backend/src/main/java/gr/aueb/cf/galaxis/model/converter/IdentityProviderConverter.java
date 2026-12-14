package gr.aueb.cf.galaxis.model.converter;

import gr.aueb.cf.galaxis.core.CodeListCache;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.IdentityProvider;
import jakarta.persistence.Converter;

@Converter
public class IdentityProviderConverter extends CodeListEnumConverter<IdentityProvider> {

    public IdentityProviderConverter(CodeListCache cache) {
        super(cache, CodeLists.IDENTITY_PROVIDER_ENUM);
    }
}
