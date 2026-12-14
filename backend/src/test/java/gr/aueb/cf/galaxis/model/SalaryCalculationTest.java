package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalaryCalculationTest {
    private final SalaryRateYear year = new SalaryRateYear(2026, rates(brackets(), reductions(), null));

    SalaryCalculationTest() throws EntityInvalidArgumentException {
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static List<SalaryRates.Bracket> scale(Integer maxAge, int children, int... rates) {
        String[] limits = {"10000", "20000", "30000", "40000", "60000", null};
        List<SalaryRates.Bracket> list = new ArrayList<>();
        for (int i = 0; i < limits.length; i++) {
            list.add(new SalaryRates.Bracket(maxAge, children, limits[i] == null ? null : d(limits[i]),
                    BigDecimal.valueOf(rates[i])));
        }
        return list;
    }

    // Η κλίμακα του V24 για το 2026.
    private static List<SalaryRates.Bracket> brackets() {
        List<SalaryRates.Bracket> list = new ArrayList<>();
        list.addAll(scale(null, 0, 9, 20, 26, 34, 39, 44));
        list.addAll(scale(null, 1, 9, 18, 24, 34, 39, 44));
        list.addAll(scale(null, 2, 9, 16, 22, 34, 39, 44));
        list.addAll(scale(null, 3, 9, 14, 20, 34, 39, 44));
        list.addAll(scale(null, 4, 0, 0, 18, 34, 39, 44));
        list.addAll(scale(25, 0, 0, 0, 26, 34, 39, 44));
        list.addAll(scale(30, 0, 9, 9, 26, 34, 39, 44));
        return list;
    }

    private static List<SalaryRates.Reduction> reductions() {
        return List.of(reduction(0, "777"), reduction(1, "900"), reduction(2, "1120"), reduction(3, "1340"),
                reduction(4, "1580"), reduction(5, "1800"));
    }

    private static SalaryRates.Reduction reduction(int children, String amount) {
        return new SalaryRates.Reduction(children, d(amount), d("12000"), d("20"));
    }

    private static SalaryRates rates(List<SalaryRates.Bracket> brackets, List<SalaryRates.Reduction> reductions,
                                     String source) {
        return new SalaryRates(d("13.37"), d("21.79"), d("7761.94"), source,
                source == null ? null : LocalDate.of(2026, 12, 11), brackets, reductions);
    }

    private SalaryCalculation gross(String annual, int children, int age) {
        return SalaryCalculation.fromGross(year, d(annual), 14, children, age);
    }

    @Test
    void twentyThousandGrossWithoutChildren() {
        SalaryCalculation result = gross("20000", 0, 35);

        assertThat(result.grossPerPayment()).isEqualByComparingTo("1428.57");
        assertThat(result.employeeContributions()).isEqualByComparingTo("2674.00");
        assertThat(result.taxableIncome()).isEqualByComparingTo("17326.00");
        assertThat(result.taxBeforeReduction()).isEqualByComparingTo("2365.20");
        // 777 − (17.326 − 12.000) × 20 / 1.000
        assertThat(result.taxReduction()).isEqualByComparingTo("670.48");
        assertThat(result.incomeTax()).isEqualByComparingTo("1694.72");
        assertThat(result.netAnnual()).isEqualByComparingTo("15631.28");
        assertThat(result.netPerPayment()).isEqualByComparingTo("1116.52");
        assertThat(result.employerCost()).isEqualByComparingTo("24358.00");
        assertThat(result.brackets()).hasSize(6);
        assertThat(result.brackets().get(1).taxed()).isEqualByComparingTo("7326.00");
    }

    @Test
    void childrenLowerTheRatesAndRaiseTheReduction() {
        SalaryCalculation none = gross("40000", 0, 35);
        SalaryCalculation two = gross("40000", 2, 35);

        assertThat(none.incomeTax()).isEqualByComparingTo("6757.72");
        assertThat(two.taxBeforeReduction()).isEqualByComparingTo("6281.68");
        assertThat(two.taxReduction()).isEqualByComparingTo("666.96");
        assertThat(two.netAnnual()).isEqualByComparingTo("29037.29");
    }

    @Test
    void moreChildrenThanTheYearHasUseTheLastScale() {
        SalaryCalculation six = gross("40000", 6, 35);

        assertThat(six.brackets().get(0).ratePct()).isEqualByComparingTo("0");
        // ο ίδιος κανόνας και στη μείωση: 6 παιδιά = η γραμμή των 5
        assertThat(six.taxReduction()).isEqualByComparingTo(
                d("1800").subtract(d("453.04")));
    }

    @Test
    void youngEmployeesPayNoTaxUpToTwentyThousand() {
        assertThat(gross("20000", 0, 24).incomeTax()).isEqualByComparingTo("0");
        assertThat(gross("20000", 0, 25).brackets().get(1).ratePct()).isEqualByComparingTo("0");
        assertThat(gross("20000", 0, 28).brackets().get(1).ratePct()).isEqualByComparingTo("9");
        assertThat(gross("20000", 0, 31).brackets().get(1).ratePct()).isEqualByComparingTo("20");
        // η ομάδα των νέων έχει μόνο «χωρίς παιδιά», άρα ισχύει και με παιδιά
        assertThat(gross("20000", 2, 24).brackets().get(1).ratePct()).isEqualByComparingTo("0");
    }

    @Test
    void contributionsStopAtTheCeiling() {
        SalaryCalculation high = gross("140000", 0, 35);

        assertThat(high.employeeContributions()).isEqualByComparingTo("14528.80");
        assertThat(high.taxReduction()).isEqualByComparingTo("0");
    }

    @Test
    void netToGrossGivesBackTheGross() {
        SalaryCalculation forward = gross("33500", 1, 40);
        SalaryCalculation back = SalaryCalculation.fromNet(year, forward.netAnnual(), 14, 1, 40);

        assertThat(back.netAnnual()).isEqualByComparingTo(forward.netAnnual());
        assertThat(back.grossAnnual().subtract(forward.grossAnnual()).abs()).isLessThanOrEqualTo(d("0.05"));
    }

    @Test
    void aScaleNeedsTheGeneralCaseAndOneOpenBracket() {
        List<SalaryRates.Bracket> onlyYoung = scale(25, 0, 0, 0, 26, 34, 39, 44);
        assertThatThrownBy(() -> new SalaryRateYear(2027, rates(onlyYoung, reductions(), null)))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("any age without children");

        List<SalaryRates.Bracket> twoOpen = new ArrayList<>(scale(null, 0, 9, 20, 26, 34, 39, 44));
        twoOpen.add(new SalaryRates.Bracket(null, 0, null, d("50")));
        assertThatThrownBy(() -> new SalaryRateYear(2027, rates(twoOpen, reductions(), null)))
                .isInstanceOf(EntityInvalidArgumentException.class);

        assertThatThrownBy(() -> new SalaryRateYear(2027, rates(brackets(), List.of(reduction(1, "900")), null)))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("without children");
    }

    @Test
    void aYearIsActivatedWithOrWithoutSourceAndCheckDate() throws Exception {
        year.update(rates(brackets(), reductions(), null));
        year.activate();
        assertThat(year.isActive()).isTrue();
        assertThat(year.getSourceUrl()).isNull();

        year.update(rates(brackets(), reductions(), "https://www.aade.gr"));
        assertThat(year.getSourceUrl()).isEqualTo("https://www.aade.gr");
        year.update(rates(brackets(), reductions(), null));
        assertThat(year.isActive()).isTrue();
        assertThat(year.getSourceUrl()).isNull();
    }
}
