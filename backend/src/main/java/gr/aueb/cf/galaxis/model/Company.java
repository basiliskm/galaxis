package gr.aueb.cf.galaxis.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "companies")
public class Company extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Κλείδωμα για τον κανόνα «τουλάχιστον ένας Head of HR» (V35): το ανεβάζει όποια αλλαγή αφαιρεί Head of HR.
    @Version
    @Column(nullable = false)
    private Long version;

    @Column(nullable = false, unique = true, length = 150)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String mission;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "size_id")
    private CodeListValue size;

    @Column(length = 255)
    private String website;

    @Column(name = "vat_number", unique = true, length = 9, columnDefinition = "CHAR(9)")
    private String vatNumber;

    @Column(length = 150)
    private String email;

    @Column(length = 30)
    private String phone;

    @Column(length = 255)
    private String address;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "city_id")
    private CodeListValue city;

    @Column(name = "logo_path", length = 255)
    private String logoPath;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "company", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<CompanySector> sectors = new HashSet<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "company", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<CompanyOffice> offices = new HashSet<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "company", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<CompanyTechnology> technologies = new HashSet<>();

    public static final int MAX_SECTORS = 5;
    public static final int MAX_TECHNOLOGIES = 30;

    public Company(String name, String description, String website) {
        this.name = name.strip();
        this.description = description;
        this.website = website;
    }

    // Από την εγγραφή ενός εργοδότη.
    public static Company registered(String name, String vatNumber, CodeListValue city, String website) {
        Company company = new Company(name, null, blankToNull(website));
        company.vatNumber = vatNumber;
        company.city = city;
        return company;
    }

    public Company(String name, String vatNumber, CodeListValue city, String description, String website) {
        this(name, description, blankToNull(website));
        this.vatNumber = vatNumber;
        this.city = city;
    }

    public List<CodeListValue> getSectors() {
        return sorted(sectors.stream().map(CompanySector::getSector).toList());
    }

    public List<CodeListValue> getOffices() {
        return sorted(offices.stream().map(CompanyOffice::getCity).toList());
    }

    // Η έδρα και τα γραφεία: εκεί τη βρίσκει ο χάρτης της αρχικής.
    public List<Long> getCityIds() {
        Set<Long> ids = new LinkedHashSet<>();
        if (city != null) {
            ids.add(city.getId());
        }
        getOffices().forEach(office -> ids.add(office.getId()));
        return List.copyOf(ids);
    }

    public void changeProfile(Profile profile) {
        if (profile.sectors().size() > MAX_SECTORS) {
            throw new IllegalArgumentException("A company has at most " + MAX_SECTORS + " sectors");
        }
        requireList(profile.city(), CodeLists.CITY);
        requireList(profile.size(), CodeLists.COMPANY_SIZE);
        profile.sectors().forEach(sector -> requireList(sector, CodeLists.SECTOR));
        profile.offices().forEach(office -> requireList(office, CodeLists.CITY));

        this.name = profile.name().strip();
        this.description = blankToNull(profile.description());
        this.mission = blankToNull(profile.mission());
        this.website = blankToNull(profile.website());
        this.email = blankToNull(profile.email());
        this.phone = blankToNull(profile.phone());
        this.address = blankToNull(profile.address());
        this.city = profile.city();
        this.size = profile.size();
        replace(sectors, profile.sectors(), CompanySector::getSector, sector -> new CompanySector(this, sector));
        // Η έδρα δεν γράφεται δεύτερη φορά στα γραφεία.
        List<CodeListValue> offices = profile.offices().stream().filter(office -> !office.equals(city)).toList();
        replace(this.offices, offices, CompanyOffice::getCity, office -> new CompanyOffice(this, office));
    }

    public List<CodeListValue> getTechnologies() {
        return sorted(technologies.stream().map(CompanyTechnology::getTechnology).toList());
    }

    public void changeTechnologies(List<CodeListValue> wanted) {
        if (new HashSet<>(wanted).size() > MAX_TECHNOLOGIES) {
            throw new IllegalArgumentException("A company has at most " + MAX_TECHNOLOGIES + " technologies");
        }
        wanted.forEach(technology -> requireList(technology, CodeLists.TECHNOLOGY));
        replace(technologies, wanted, CompanyTechnology::getTechnology,
                technology -> new CompanyTechnology(this, technology));
    }

    public void changeLogo(String logoPath) {
        this.logoPath = logoPath;
    }

    public void changeVatNumber(String vatNumber) {
        this.vatNumber = vatNumber;
    }

    public record Profile(String name, String description, String mission, String website, String email,
                          String phone, String address, CodeListValue city, CodeListValue size,
                          List<CodeListValue> sectors, List<CodeListValue> offices) {
    }

    private static <T> void replace(Set<T> rows, List<CodeListValue> wanted, Function<T, CodeListValue> valueOf,
                                    Function<CodeListValue, T> create) {
        Set<CodeListValue> keep = new LinkedHashSet<>(wanted);
        rows.removeIf(row -> !keep.contains(valueOf.apply(row)));
        Set<CodeListValue> present = new HashSet<>(rows.stream().map(valueOf).toList());
        keep.stream().filter(value -> !present.contains(value)).forEach(value -> rows.add(create.apply(value)));
    }

    private static void requireList(CodeListValue value, String listCode) {
        if (value != null && !value.belongsTo(listCode)) {
            throw new IllegalArgumentException(value.getUcode() + " is not a value of list " + listCode);
        }
    }

    private static List<CodeListValue> sorted(List<CodeListValue> values) {
        return values.stream()
                .sorted(Comparator.comparingInt(CodeListValue::getDisplayOrder).thenComparing(CodeListValue::getUcode))
                .toList();
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Company other)) return false;
        return Objects.equals(name, other.getName());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(name);
    }
}
