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

import java.math.BigDecimal;
import java.util.List;

public interface ISalaryService {
    SalaryRateYearDTO getActiveRates() throws EntityNotFoundException;

    SalaryCalculationDTO calculate(SalaryCalculationRequestDTO request)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    List<SalaryNetDTO> estimateNet(List<BigDecimal> grossAnnual);

    // ο admin

    List<SalaryYearSummaryDTO> getYears();

    SalaryRateYearDTO getYear(int taxYear) throws EntityNotFoundException;

    SalaryRateYearDTO createYear(SalaryRateYearInsertDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException;

    SalaryRateYearDTO updateYear(int taxYear, SalaryRateYearInsertDTO dto)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    SalaryRateYearDTO setActive(int taxYear, boolean active) throws EntityNotFoundException;
}
