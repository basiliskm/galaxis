package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "salary_rate_years")
public class SalaryRateYear extends AbstractEntity {
    public static final String CODE = "SalaryRates";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tax_year", nullable = false, updatable = false)
    private int taxYear;

    @Column(name = "employee_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal employeePct;

    @Column(name = "employer_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal employerPct;

    @Column(name = "contribution_ceiling", nullable = false, precision = 10, scale = 2)
    private BigDecimal contributionCeiling;

    @Column(name = "source_url", length = 500)
    private String sourceUrl;

    @Column(name = "checked_on")
    private LocalDate checkedOn;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @OneToMany(mappedBy = "rateYear", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<SalaryTaxBracket> brackets = new ArrayList<>();

    @OneToMany(mappedBy = "rateYear", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<SalaryTaxReduction> reductions = new ArrayList<>();

    public SalaryRateYear(int taxYear, SalaryRates rates) throws EntityInvalidArgumentException {
        if (taxYear < 2000 || taxYear > 2100) {
            throw new EntityInvalidArgumentException(CODE, "The year must be between 2000 and 2100");
        }
        this.taxYear = taxYear;
        update(rates);
    }

    public List<SalaryTaxBracket> getBrackets() {
        return Collections.unmodifiableList(brackets);
    }

    public List<SalaryTaxReduction> getReductions() {
        return Collections.unmodifiableList(reductions);
    }

    // Πριν από το update σε υπάρχον έτος: οι παλιές γραμμές πρέπει να σβηστούν πριν μπουν οι νέες,
    // αλλιώς το Hibernate γράφει πρώτα τις νέες και σκάει το μοναδικό (έτος, παιδιά) της μείωσης.
    public void clearScales() {
        brackets.clear();
        reductions.clear();
    }

    public void update(SalaryRates rates) throws EntityInvalidArgumentException {
        checkPercent(rates.employeePct(), "employee contribution");
        checkPercent(rates.employerPct(), "employer contribution");
        if (rates.contributionCeiling() == null || rates.contributionCeiling().signum() <= 0) {
            throw new EntityInvalidArgumentException(CODE, "The contribution ceiling must be positive");
        }
        checkBrackets(rates.brackets());
        checkReductions(rates.reductions());

        this.employeePct = rates.employeePct();
        this.employerPct = rates.employerPct();
        this.contributionCeiling = rates.contributionCeiling();
        this.sourceUrl = blank(rates.sourceUrl()) ? null : rates.sourceUrl().trim();
        this.checkedOn = rates.checkedOn();
        brackets.clear();
        rates.brackets().forEach(b ->
                brackets.add(new SalaryTaxBracket(this, b.maxAge(), b.children(), b.upTo(), b.ratePct())));
        reductions.clear();
        rates.reductions().forEach(r -> reductions.add(new SalaryTaxReduction(this, r.children(), r.amount(),
                r.phaseOutFrom(), r.phaseOutPer1000() == null ? BigDecimal.ZERO : r.phaseOutPer1000())));
    }

    // Πηγή και ημερομηνία ελέγχου είναι προαιρετικές (απόφαση χρήστη 14/12): ο υπολογιστής τις δείχνει όταν υπάρχουν.
    public void activate() {
        active = true;
    }

    public void deactivate() {
        active = false;
    }

    private static void checkPercent(BigDecimal value, String what) throws EntityInvalidArgumentException {
        if (value == null || value.signum() < 0 || value.compareTo(HUNDRED) > 0) {
            throw new EntityInvalidArgumentException(CODE, "The " + what + " must be between 0 and 100");
        }
    }

    private static void checkBrackets(List<SalaryRates.Bracket> list) throws EntityInvalidArgumentException {
        if (list == null || list.isEmpty()) {
            throw new EntityInvalidArgumentException(CODE, "The tax scale is empty");
        }
        for (SalaryRates.Bracket b : list) {
            checkPercent(b.ratePct(), "tax rate");
            if (b.maxAge() != null && (b.maxAge() < 18 || b.maxAge() > 100)) {
                throw new EntityInvalidArgumentException(CODE, "An age group must be between 18 and 100");
            }
            if (b.children() < 0 || b.children() > 20) {
                throw new EntityInvalidArgumentException(CODE, "The number of children must be between 0 and 20");
            }
            if (b.upTo() != null && b.upTo().signum() <= 0) {
                throw new EntityInvalidArgumentException(CODE, "A bracket limit must be positive");
            }
        }
        Map<List<Integer>, List<SalaryRates.Bracket>> scales = list.stream()
                .collect(Collectors.groupingBy(b -> Arrays.asList(b.maxAge(), b.children())));
        if (!scales.containsKey(Arrays.asList(null, 0))) {
            throw new EntityInvalidArgumentException(CODE, "The scale for any age without children is missing");
        }
        for (List<SalaryRates.Bracket> scale : scales.values()) {
            long open = scale.stream().filter(b -> b.upTo() == null).count();
            Set<BigDecimal> limits = new HashSet<>();
            boolean repeated = scale.stream().filter(b -> b.upTo() != null)
                    .anyMatch(b -> !limits.add(b.upTo().stripTrailingZeros()));
            if (open != 1 || repeated) {
                throw new EntityInvalidArgumentException(CODE,
                        "Every scale needs different limits and exactly one last bracket without limit");
            }
        }
    }

    private static void checkReductions(List<SalaryRates.Reduction> list) throws EntityInvalidArgumentException {
        if (list == null || list.stream().noneMatch(r -> r.children() == 0)) {
            throw new EntityInvalidArgumentException(CODE, "The tax reduction without children is missing");
        }
        Set<Integer> children = new HashSet<>();
        for (SalaryRates.Reduction r : list) {
            if (r.children() < 0 || r.children() > 20 || !children.add(r.children())) {
                throw new EntityInvalidArgumentException(CODE,
                        "Every number of children, from 0 to 20, has one tax reduction");
            }
            if (r.amount() == null || r.amount().signum() < 0
                    || (r.phaseOutFrom() != null && r.phaseOutFrom().signum() < 0)
                    || (r.phaseOutPer1000() != null && r.phaseOutPer1000().signum() < 0)) {
                throw new EntityInvalidArgumentException(CODE, "A tax reduction cannot be negative");
            }
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
