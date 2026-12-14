package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.SalaryCalculationDTO;
import gr.aueb.cf.galaxis.dto.SalaryCalculationRequestDTO;
import gr.aueb.cf.galaxis.dto.SalaryNetDTO;
import gr.aueb.cf.galaxis.dto.SalaryRateYearDTO;
import gr.aueb.cf.galaxis.dto.SalaryRateYearInsertDTO;
import gr.aueb.cf.galaxis.dto.SalaryYearSummaryDTO;
import gr.aueb.cf.galaxis.service.ISalaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/salary")
@RequiredArgsConstructor
@Tag(name = "Salary", description = "Gross ↔ net salary of an employee, with the rates the admin keeps")
public class SalaryRestController {
    private final ISalaryService salaryService;

    @Operation(summary = "The rates the calculator uses (everyone)", responses = {
            @ApiResponse(responseCode = "200", description = "The active year"),
            @ApiResponse(responseCode = "404", description = "No year is active (SalaryRatesNotFound)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @GetMapping("/rates")
    public ResponseEntity<SalaryRateYearDTO> getRates() throws EntityNotFoundException {
        return ResponseEntity.ok(salaryService.getActiveRates());
    }

    @Operation(summary = "Gross → net or net → gross, per payment or per year (everyone)",
            description = "e.g. ?amount=2000&basis=GROSS&period=MONTHLY&payments=14&children=0&age=35",
            responses = {
            @ApiResponse(responseCode = "200", description = "The breakdown"),
            @ApiResponse(responseCode = "400", description = "Invalid amount, payments (12 or 14), children or age",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "404", description = "No year is active (SalaryRatesNotFound)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @GetMapping("/calculate")
    public ResponseEntity<SalaryCalculationDTO> calculate(@Valid @ModelAttribute SalaryCalculationRequestDTO request)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        return ResponseEntity.ok(salaryService.calculate(request));
    }

    @Operation(summary = "About how much net a yearly gross salary gives (everyone)",
            description = "For job postings: 14 payments, no children, over the age limits of young employees. "
                    + "Empty when no year is active. e.g. ?gross=30000&gross=40000")
    @GetMapping("/net")
    public ResponseEntity<List<SalaryNetDTO>> estimateNet(@RequestParam(name = "gross", required = false)
                                                          List<BigDecimal> grossAnnual) {
        return ResponseEntity.ok(salaryService.estimateNet(grossAnnual));
    }

    // ο admin

    @Operation(summary = "Every year with rates, newest first (admin)")
    @GetMapping("/years")
    public ResponseEntity<List<SalaryYearSummaryDTO>> getYears() {
        return ResponseEntity.ok(salaryService.getYears());
    }

    @Operation(summary = "The rates of a year, active or not (admin)")
    @GetMapping("/years/{taxYear}")
    public ResponseEntity<SalaryRateYearDTO> getYear(@PathVariable int taxYear) throws EntityNotFoundException {
        return ResponseEntity.ok(salaryService.getYear(taxYear));
    }

    @Operation(summary = "Rates for a new year, inactive until the admin activates it (admin)", responses = {
            @ApiResponse(responseCode = "201", description = "The new year"),
            @ApiResponse(responseCode = "400", description = "Invalid rates (SalaryRatesInvalidArgument)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "The year exists (SalaryRatesAlreadyExists)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/years")
    public ResponseEntity<SalaryRateYearDTO> createYear(@Valid @RequestBody SalaryRateYearInsertDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException {
        return ResponseEntity.status(HttpStatus.CREATED).body(salaryService.createYear(dto));
    }

    @Operation(summary = "New rates of a year: the whole scale and reductions are replaced (admin)")
    @PutMapping("/years/{taxYear}")
    public ResponseEntity<SalaryRateYearDTO> updateYear(@PathVariable int taxYear,
                                                        @Valid @RequestBody SalaryRateYearInsertDTO dto)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        return ResponseEntity.ok(salaryService.updateYear(taxYear, dto));
    }

    @Operation(summary = "The calculator uses this year; the previous one stops (admin)")
    @PutMapping("/years/{taxYear}/active")
    public ResponseEntity<SalaryRateYearDTO> activate(@PathVariable int taxYear) throws EntityNotFoundException {
        return ResponseEntity.ok(salaryService.setActive(taxYear, true));
    }

    @Operation(summary = "The calculator stops using this year (admin)")
    @DeleteMapping("/years/{taxYear}/active")
    public ResponseEntity<SalaryRateYearDTO> deactivate(@PathVariable int taxYear) throws EntityNotFoundException {
        return ResponseEntity.ok(salaryService.setActive(taxYear, false));
    }
}
