package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.SalaryCalculationDTO;
import gr.aueb.cf.galaxis.dto.SalaryCalculationRequestDTO;
import gr.aueb.cf.galaxis.dto.SalaryNetDTO;
import gr.aueb.cf.galaxis.dto.SalaryRateYearDTO;
import gr.aueb.cf.galaxis.dto.SalaryRateYearInsertDTO;
import gr.aueb.cf.galaxis.dto.SalaryYearSummaryDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.SalaryCalculation;
import gr.aueb.cf.galaxis.model.SalaryRateYear;
import gr.aueb.cf.galaxis.model.SalaryRates;
import gr.aueb.cf.galaxis.repository.SalaryRateYearRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class SalaryService implements ISalaryService {
    // Το «≈ καθαρά» μιας αγγελίας: 14 μισθοί, χωρίς παιδιά, πάνω από τα όρια των νέων.
    private static final int ESTIMATE_PAYMENTS = 14;
    private static final int ESTIMATE_AGE = 35;
    private static final int MAX_ESTIMATES = 100;

    private final SalaryRateYearRepository repository;
    private final Mapper mapper;

    @Override
    @Transactional(readOnly = true)
    public SalaryRateYearDTO getActiveRates() throws EntityNotFoundException {
        return mapper.mapToSalaryRateYearDTO(requireActive());
    }

    @Override
    @Transactional(readOnly = true)
    public SalaryCalculationDTO calculate(SalaryCalculationRequestDTO request)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        int payments = request.payments();
        if (payments != 12 && payments != 14) {
            throw new EntityInvalidArgumentException("Salary", "A year has 12 or 14 payments");
        }
        SalaryRateYear year = requireActive();
        BigDecimal annual = request.period() == SalaryCalculationRequestDTO.Period.ANNUAL
                ? request.amount()
                : request.amount().multiply(BigDecimal.valueOf(payments));
        SalaryCalculation result = request.basis() == SalaryCalculationRequestDTO.Basis.GROSS
                ? SalaryCalculation.fromGross(year, annual, payments, request.children(), request.age())
                : SalaryCalculation.fromNet(year, annual, payments, request.children(), request.age());
        return mapper.mapToSalaryCalculationDTO(year, result);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SalaryNetDTO> estimateNet(List<BigDecimal> grossAnnual) {
        Optional<SalaryRateYear> year = repository.findFirstByActiveTrue();
        if (year.isEmpty() || grossAnnual == null) {
            return List.of();
        }
        return grossAnnual.stream()
                .filter(gross -> gross != null && gross.signum() > 0)
                .distinct()
                .limit(MAX_ESTIMATES)
                .map(gross -> SalaryCalculation.fromGross(year.get(), gross, ESTIMATE_PAYMENTS, 0, ESTIMATE_AGE))
                .map(result -> new SalaryNetDTO(result.grossAnnual(), result.netAnnual(), result.netPerPayment()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SalaryYearSummaryDTO> getYears() {
        return repository.findAllByOrderByTaxYearDesc().stream()
                .map(y -> new SalaryYearSummaryDTO(y.getTaxYear(), y.isActive(), y.getCheckedOn()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SalaryRateYearDTO getYear(int taxYear) throws EntityNotFoundException {
        return mapper.mapToSalaryRateYearDTO(requireYear(taxYear));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalaryRateYearDTO createYear(SalaryRateYearInsertDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException {
        if (repository.existsByTaxYear(dto.taxYear())) {
            throw new EntityAlreadyExistsException(SalaryRateYear.CODE, "The year " + dto.taxYear() + " exists");
        }
        SalaryRateYear year = repository.save(new SalaryRateYear(dto.taxYear(), toRates(dto)));
        return mapper.mapToSalaryRateYearDTO(year);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalaryRateYearDTO updateYear(int taxYear, SalaryRateYearInsertDTO dto)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        SalaryRateYear year = requireYear(taxYear);
        SalaryRates rates = toRates(dto);
        year.clearScales();
        repository.flush();
        year.update(rates);
        return mapper.mapToSalaryRateYearDTO(repository.saveAndFlush(year));
    }

    // Ένα ενεργό έτος τη φορά: η ενεργοποίηση σβήνει το προηγούμενο.
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalaryRateYearDTO setActive(int taxYear, boolean active)
            throws EntityNotFoundException {
        SalaryRateYear year = requireYear(taxYear);
        if (active) {
            year.activate();
            repository.findFirstByActiveTrue()
                    .filter(current -> !current.getId().equals(year.getId()))
                    .ifPresent(SalaryRateYear::deactivate);
        } else {
            year.deactivate();
        }
        return mapper.mapToSalaryRateYearDTO(year);
    }

    private SalaryRateYear requireActive() throws EntityNotFoundException {
        return repository.findFirstByActiveTrue()
                .orElseThrow(() -> new EntityNotFoundException(SalaryRateYear.CODE, "No year is active"));
    }

    private SalaryRateYear requireYear(int taxYear) throws EntityNotFoundException {
        return repository.findByTaxYear(taxYear)
                .orElseThrow(() -> new EntityNotFoundException(SalaryRateYear.CODE, "No rates for " + taxYear));
    }

    private static SalaryRates toRates(SalaryRateYearInsertDTO dto) {
        return new SalaryRates(dto.employeePct(), dto.employerPct(), dto.contributionCeiling(), dto.sourceUrl(),
                dto.checkedOn(),
                dto.brackets().stream()
                        .map(b -> new SalaryRates.Bracket(b.maxAge(), b.children(), b.upTo(), b.ratePct()))
                        .toList(),
                dto.reductions().stream()
                        .map(r -> new SalaryRates.Reduction(r.children(), r.amount(), r.phaseOutFrom(),
                                r.phaseOutPer1000()))
                        .toList());
    }
}
