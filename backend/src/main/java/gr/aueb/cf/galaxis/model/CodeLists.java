package gr.aueb.cf.galaxis.model;

import java.util.List;
import java.util.Map;

public final class CodeLists {
    public static final String APP_ROLES = "APP_ROLES";
    public static final String ACTIVE_STATUS = "ACTIVE_STATUS";
    public static final String EMPLOYMENT_STATUS = "EMPLOYMENT_STATUS";
    public static final String JOB_CATEGORY = "JOB_CATEGORY";
    public static final String LOGIN_EVENTS = "LOGIN_EVENTS";
    public static final String WORK_MODE = "WORK_MODE";
    public static final String EMPLOYMENT_TYPE = "EMPLOYMENT_TYPE";
    public static final String JOB_STATUS = "JOB_STATUS";
    public static final String APPLICATION_STATUS = "APPLICATION_STATUS";
    public static final String VERIFICATION_PURPOSE = "VERIFICATION_PURPOSE";
    public static final String EXPERIENCE_LEVEL = "EXPERIENCE_LEVEL";
    public static final String IDENTITY_PROVIDER = "IDENTITY_PROVIDER";
    public static final String NOTIFICATION_TYPE = "NOTIFICATION_TYPE";
    public static final String LANGUAGE = "LANGUAGE";

    public static final String JOB_CATEGORY_PREFIX = "CAT_";

    public static final String CITY = "CITY";
    public static final String COMPANY_SIZE = "COMPANY_SIZE";
    public static final String SECTOR = "SECTOR";
    public static final String TECH_GROUP = "TECH_GROUP";
    public static final String TECHNOLOGY = "TECHNOLOGY";

    private static final Map<String, String> VALUE_PREFIXES = Map.of(
            JOB_CATEGORY, JOB_CATEGORY_PREFIX,
            EMPLOYMENT_STATUS, "EMP_",
            CITY, "CITY_",
            COMPANY_SIZE, "SIZE_",
            SECTOR, "SEC_",
            TECH_GROUP, "TG_",
            TECHNOLOGY, "TECH_");

    // Λίστα → η λίστα των ομάδων της. Ο trigger του code_list_values ξέρει μόνο το TECHNOLOGY → TECH_GROUP (V20).
    private static final Map<String, String> GROUP_LISTS = Map.of(TECHNOLOGY, TECH_GROUP);

    public static String valuePrefix(String listCode) {
        return VALUE_PREFIXES.getOrDefault(listCode, listCode + "_");
    }

    public static String groupListOf(String listCode) {
        return GROUP_LISTS.get(listCode);
    }

    public static boolean isBoundToEnum(String listCode) {
        return ENUMS.stream().anyMatch(binding -> binding.listCode().equals(listCode));
    }

    public record EnumBinding<E extends Enum<E>>(Class<E> type, String listCode, String prefix) {
        public String ucodeOf(E value) {
            return prefix + value.name();
        }
    }

    public static final EnumBinding<Role> ROLE =
            new EnumBinding<>(Role.class, APP_ROLES, "ROLE_");
    public static final EnumBinding<AccountStatus> ACCOUNT_STATUS =
            new EnumBinding<>(AccountStatus.class, ACTIVE_STATUS, "ACC_");
    public static final EnumBinding<LoginEvent> LOGIN_EVENT =
            new EnumBinding<>(LoginEvent.class, LOGIN_EVENTS, "");
    public static final EnumBinding<WorkMode> WORK_MODE_ENUM =
            new EnumBinding<>(WorkMode.class, WORK_MODE, "WM_");
    public static final EnumBinding<EmploymentType> EMPLOYMENT_TYPE_ENUM =
            new EnumBinding<>(EmploymentType.class, EMPLOYMENT_TYPE, "ET_");
    public static final EnumBinding<JobPostingStatus> JOB_STATUS_ENUM =
            new EnumBinding<>(JobPostingStatus.class, JOB_STATUS, "JOB_");
    public static final EnumBinding<ApplicationStatus> APPLICATION_STATUS_ENUM =
            new EnumBinding<>(ApplicationStatus.class, APPLICATION_STATUS, "APPL_");
    public static final EnumBinding<VerificationPurpose> VERIFICATION_PURPOSE_ENUM =
            new EnumBinding<>(VerificationPurpose.class, VERIFICATION_PURPOSE, "VER_");
    public static final EnumBinding<ExperienceLevel> EXPERIENCE_LEVEL_ENUM =
            new EnumBinding<>(ExperienceLevel.class, EXPERIENCE_LEVEL, "EXP_");
    public static final EnumBinding<IdentityProvider> IDENTITY_PROVIDER_ENUM =
            new EnumBinding<>(IdentityProvider.class, IDENTITY_PROVIDER, "IDP_");
    public static final EnumBinding<NotificationType> NOTIFICATION_TYPE_ENUM =
            new EnumBinding<>(NotificationType.class, NOTIFICATION_TYPE, "NT_");
    public static final EnumBinding<Language> LANGUAGE_ENUM =
            new EnumBinding<>(Language.class, LANGUAGE, "LANG_");

    public static final List<EnumBinding<?>> ENUMS = List.of(ROLE, ACCOUNT_STATUS, LOGIN_EVENT, WORK_MODE_ENUM,
            EMPLOYMENT_TYPE_ENUM, JOB_STATUS_ENUM, APPLICATION_STATUS_ENUM, VERIFICATION_PURPOSE_ENUM, EXPERIENCE_LEVEL_ENUM,
            IDENTITY_PROVIDER_ENUM, NOTIFICATION_TYPE_ENUM, LANGUAGE_ENUM);

    private CodeLists() {
    }
}
