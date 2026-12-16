package gr.aueb.cf.galaxis.model.converter;

import gr.aueb.cf.galaxis.core.CodeListCache;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.NotificationType;
import jakarta.persistence.Converter;

@Converter
public class NotificationTypeConverter extends CodeListEnumConverter<NotificationType> {

    public NotificationTypeConverter(CodeListCache cache) {
        super(cache, CodeLists.NOTIFICATION_TYPE_ENUM);
    }
}
