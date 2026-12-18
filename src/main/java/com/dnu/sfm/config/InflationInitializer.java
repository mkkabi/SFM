package com.dnu.sfm.config;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.NbuYearlyInflation;
import com.dnu.sfm.model.StatBureauYearlyInflation;
import com.dnu.sfm.model.WorldBankInflation;
import com.dnu.sfm.repository.NbuYearlyInflationRepository;
import com.dnu.sfm.repository.StatBureauYearlyInflationRepository;
import com.dnu.sfm.repository.WorldBankInflationRepository;
import com.dnu.sfm.service.NbuYearlyInflationService;
import com.dnu.sfm.service.StatBureauYearlyInflationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class InflationInitializer implements CommandLineRunner {

    private final StatBureauYearlyInflationRepository statBureauYearlyInflationRepository;
    private final StatBureauYearlyInflationService statBureauYearlyInflationService;

    private final NbuYearlyInflationRepository nbuYearlyInflationRepository;
    private final NbuYearlyInflationService nbuYearlyInflationService;

    private final WorldBankInflationRepository worldBankInflationRepository;

    @Override
    public void run(String... args) {
        seedStatBureauYearly();
        seedNbuYearly();
        seedWorldBankYearly();
    }

    private void seedStatBureauYearly() {
        if (statBureauYearlyInflationRepository.count() > 0) {
            log.info("StatBureau yearly inflation table already populated. Skipping seed.");
            return;
        }

        List<StatBureauYearlyInflation> records = List.of(
                sb(2006, Currency.USD, "2.54"),
                sb(2007, Currency.USD, "4.08"),
                sb(2008, Currency.USD, "0.09"),
                sb(2009, Currency.USD, "2.72"),
                sb(2010, Currency.USD, "1.5"),
                sb(2011, Currency.USD, "2.96"),
                sb(2012, Currency.USD, "1.74"),
                sb(2013, Currency.USD, "1.5"),
                sb(2014, Currency.USD, "0.76"),
                sb(2015, Currency.USD, "0.73"),
                sb(2016, Currency.USD, "2.07"),
                sb(2017, Currency.USD, "2.11"),
                sb(2018, Currency.USD, "1.91"),
                sb(2019, Currency.USD, "2.29"),
                sb(2020, Currency.USD, "1.36"),
                sb(2021, Currency.USD, "7.04"),
                sb(2022, Currency.USD, "6.45"),
                sb(2023, Currency.USD, "3.35"),
                sb(2024, Currency.USD, "2.89"),
                sb(2025, Currency.USD, "2.68")
        );

        int count = statBureauYearlyInflationService.upsertYearlyRecords(records);
        log.info("Seeded {} StatBureau yearly inflation records.", count);
    }

    private void seedNbuYearly() {
        if (nbuYearlyInflationRepository.count() > 0) {
            log.info("NBU yearly inflation table already populated. Skipping seed.");
            return;
        }

        List<NbuYearlyInflation> records = List.of(
                // 2007
                nbu(2007, "09", "4.4", "PCCP_"),
                nbu(2007, "08", "10.4", "PCCP_"),
                nbu(2007, "05", "2.3", "PCCP_"),
                nbu(2007, "04", "42.5", "PCCP_"),
                nbu(2007, "07", "9.5", "PCCP_"),
                nbu(2007, "06", "10.2", "PCCP_"),
                nbu(2007, "01", "9.7", "PCCP_"),
                nbu(2007, "02", "9.5", "DTPY_"),
                nbu(2007, "01", "23.7", "DTPY_"),
                nbu(2007, "03", "2", "PCCP_"),
                nbu(2007, "02", "7.8", "PCCP_"),
                nbu(2007, "Total", "12.8", "PCCP_"),
                nbu(2007, "09", "4.7", "DTPY_"),
                nbu(2007, "08", "-2.8", "DTPY_"),
                nbu(2007, "07", "14.1", "DTPY_"),
                nbu(2007, "06", "13.2", "DTPY_"),
                nbu(2007, "05", "2.9", "DTPY_"),
                nbu(2007, "04", "12.3", "DTPY_"),
                nbu(2007, "03", "1.9", "DTPY_"),
                nbu(2007, "Total", "16.6", "DTPY_"),
                nbu(2007, "12", "8.1", "PCCP_"),
                nbu(2007, "11", "12.7", "PCCP_"),
                nbu(2007, "12", "11.4", "DTPY_"),
                nbu(2007, "11", "16.5", "DTPY_"),
                nbu(2007, "10", "15.8", "DTPY_"),
                nbu(2007, "10", "15.5", "PCCP_"),

                // 2008
                nbu(2008, "03", "2.8", "PCCP_"),
                nbu(2008, "04", "14.2", "PCCP_"),
                nbu(2008, "01", "35.7", "PCCP_"),
                nbu(2008, "02", "14.9", "PCCP_"),
                nbu(2008, "Total", "22.3", "DTPY_"),
                nbu(2008, "09", "8.4", "PCCP_"),
                nbu(2008, "10", "29.2", "DTPY_"),
                nbu(2008, "11", "27.9", "DTPY_"),
                nbu(2008, "07", "24.5", "PCCP_"),
                nbu(2008, "12", "30.4", "DTPY_"),
                nbu(2008, "08", "0.4", "PCCP_"),
                nbu(2008, "05", "7.6", "PCCP_"),
                nbu(2008, "06", "19", "PCCP_"),
                nbu(2008, "04", "28.2", "DTPY_"),
                nbu(2008, "05", "16.2", "DTPY_"),
                nbu(2008, "06", "21.9", "DTPY_"),
                nbu(2008, "07", "22.5", "DTPY_"),
                nbu(2008, "08", "5", "DTPY_"),
                nbu(2008, "09", "17.1", "DTPY_"),
                nbu(2008, "Total", "25.2", "PCCP_"),
                nbu(2008, "12", "22.8", "PCCP_"),
                nbu(2008, "10", "22.1", "PCCP_"),
                nbu(2008, "11", "28.4", "PCCP_"),
                nbu(2008, "01", "24.5", "DTPY_"),
                nbu(2008, "02", "22.7", "DTPY_"),
                nbu(2008, "03", "4.6", "DTPY_"),

                // 2009
                nbu(2009, "10", "22.3", "PCCP_"),
                nbu(2009, "11", "16.3", "PCCP_"),
                nbu(2009, "12", "27.7", "PCCP_"),
                nbu(2009, "07", "19.2", "DTPY_"),
                nbu(2009, "Total", "12.3", "DTPY_"),
                nbu(2009, "08", "4.3", "DTPY_"),
                nbu(2009, "05", "14.3", "DTPY_"),
                nbu(2009, "06", "26.3", "DTPY_"),
                nbu(2009, "09", "11.8", "DTPY_"),
                nbu(2009, "03", "7.6", "DTPY_"),
                nbu(2009, "04", "8.2", "DTPY_"),
                nbu(2009, "01", "10.9", "DTPY_"),
                nbu(2009, "02", "38.4", "DTPY_"),
                nbu(2009, "01", "11.9", "PCCP_"),
                nbu(2009, "02", "36", "PCCP_"),
                nbu(2009, "03", "8", "PCCP_"),
                nbu(2009, "04", "25.5", "PCCP_"),
                nbu(2009, "05", "22.1", "PCCP_"),
                nbu(2009, "06", "31.5", "PCCP_"),
                nbu(2009, "07", "20.7", "PCCP_"),
                nbu(2009, "08", "7.1", "PCCP_"),
                nbu(2009, "09", "19.7", "PCCP_"),
                nbu(2009, "10", "15.1", "DTPY_"),
                nbu(2009, "Total", "15.9", "PCCP_"),
                nbu(2009, "11", "10", "DTPY_"),
                nbu(2009, "12", "19.1", "DTPY_"),

                // 2010
                nbu(2010, "04", "9.4", "PCCP_"),
                nbu(2010, "05", "3.2", "PCCP_"),
                nbu(2010, "06", "7.9", "PCCP_"),
                nbu(2010, "07", "9.6", "PCCP_"),
                nbu(2010, "08", "-6.4", "PCCP_"),
                nbu(2010, "09", "4", "PCCP_"),
                nbu(2010, "Total", "9.4", "PCCP_"),
                nbu(2010, "04", "13.8", "DTPY_"),
                nbu(2010, "03", "2.2", "DTPY_"),
                nbu(2010, "06", "5.8", "DTPY_"),
                nbu(2010, "05", "1.2", "DTPY_"),
                nbu(2010, "08", "-8.9", "DTPY_"),
                nbu(2010, "07", "6.6", "DTPY_"),
                nbu(2010, "09", "2.5", "DTPY_"),
                nbu(2010, "10", "13.1", "PCCP_"),
                nbu(2010, "11", "7.4", "PCCP_"),
                nbu(2010, "12", "9.2", "PCCP_"),
                nbu(2010, "02", "22.1", "DTPY_"),
                nbu(2010, "01", "10.6", "DTPY_"),
                nbu(2010, "11", "7.4", "DTPY_"),
                nbu(2010, "Total", "9.1", "DTPY_"),
                nbu(2010, "10", "10.3", "DTPY_"),
                nbu(2010, "01", "10.9", "PCCP_"),
                nbu(2010, "02", "25.6", "PCCP_"),
                nbu(2010, "03", "3.7", "PCCP_"),
                nbu(2010, "12", "8.7", "DTPY_"),

                // 2011
                nbu(2011, "Total", "8", "PCCP_"),
                nbu(2011, "10", "5.7", "DTPY_"),
                nbu(2011, "12", "5.4", "DTPY_"),
                nbu(2011, "11", "7.2", "DTPY_"),
                nbu(2011, "02", "16", "PCCP_"),
                nbu(2011, "01", "6.4", "PCCP_"),
                nbu(2011, "04", "17.1", "PCCP_"),
                nbu(2011, "03", "1.6", "PCCP_"),
                nbu(2011, "03", "1", "DTPY_"),
                nbu(2011, "Total", "4.6", "DTPY_"),
                nbu(2011, "02", "8.8", "DTPY_"),
                nbu(2011, "01", "1.7", "DTPY_"),
                nbu(2011, "07", "20.9", "DTPY_"),
                nbu(2011, "06", "6.7", "PCCP_"),
                nbu(2011, "05", "2.9", "PCCP_"),
                nbu(2011, "06", "6.4", "DTPY_"),
                nbu(2011, "05", "3.5", "DTPY_"),
                nbu(2011, "08", "0.6", "PCCP_"),
                nbu(2011, "04", "11", "DTPY_"),
                nbu(2011, "07", "17.6", "PCCP_"),
                nbu(2011, "09", "3.7", "PCCP_"),
                nbu(2011, "09", "3.2", "DTPY_"),
                nbu(2011, "08", "3.5", "DTPY_"),
                nbu(2011, "11", "7.8", "PCCP_"),
                nbu(2011, "10", "8.9", "PCCP_"),
                nbu(2011, "12", "7.3", "PCCP_"),

                // 2012
                nbu(2012, "09", "0.2", "DTPY_"),
                nbu(2012, "05", "0.5", "DTPY_"),
                nbu(2012, "06", "2", "DTPY_"),
                nbu(2012, "Total", "0.6", "PCCP_"),
                nbu(2012, "07", "4.1", "DTPY_"),
                nbu(2012, "08", "1.4", "DTPY_"),
                nbu(2012, "11", "4.6", "PCCP_"),
                nbu(2012, "01", "-2.3", "DTPY_"),
                nbu(2012, "12", "3.6", "PCCP_"),
                nbu(2012, "02", "7", "DTPY_"),
                nbu(2012, "03", "-2.3", "DTPY_"),
                nbu(2012, "04", "0.7", "DTPY_"),
                nbu(2012, "10", "5.1", "PCCP_"),
                nbu(2012, "08", "2", "PCCP_"),
                nbu(2012, "09", "1.5", "PCCP_"),
                nbu(2012, "06", "3.7", "PCCP_"),
                nbu(2012, "07", "8.2", "PCCP_"),
                nbu(2012, "12", "2.2", "DTPY_"),
                nbu(2012, "Total", "-0.2", "DTPY_"),
                nbu(2012, "01", "-2.1", "PCCP_"),
                nbu(2012, "04", "2.6", "PCCP_"),
                nbu(2012, "05", "1.9", "PCCP_"),
                nbu(2012, "10", "4.4", "DTPY_"),
                nbu(2012, "02", "7.5", "PCCP_"),
                nbu(2012, "11", "2.8", "DTPY_"),
                nbu(2012, "03", "-1.1", "PCCP_"),

                // 2013
                nbu(2013, "03", "-3", "PCCP_"),
                nbu(2013, "04", "0.3", "PCCP_"),
                nbu(2013, "05", "-0.3", "PCCP_"),
                nbu(2013, "06", "2.3", "PCCP_"),
                nbu(2013, "Total", "-0.3", "PCCP_"),
                nbu(2013, "01", "-2.2", "PCCP_"),
                nbu(2013, "02", "8.4", "PCCP_"),
                nbu(2013, "04", "0.3", "DTPY_"),
                nbu(2013, "05", "-0.7", "DTPY_"),
                nbu(2013, "02", "10.1", "DTPY_"),
                nbu(2013, "03", "-3.5", "DTPY_"),
                nbu(2013, "01", "-0.7", "DTPY_"),
                nbu(2013, "08", "0.7", "DTPY_"),
                nbu(2013, "09", "-0.3", "DTPY_"),
                nbu(2013, "06", "3", "DTPY_"),
                nbu(2013, "07", "1.3", "DTPY_"),
                nbu(2013, "10", "3.4", "PCCP_"),
                nbu(2013, "11", "1.9", "PCCP_"),
                nbu(2013, "12", "2", "PCCP_"),
                nbu(2013, "Total", "0.5", "DTPY_"),
                nbu(2013, "11", "1.4", "DTPY_"),
                nbu(2013, "12", "2.5", "DTPY_"),
                nbu(2013, "10", "1.5", "DTPY_"),
                nbu(2013, "07", "2", "PCCP_"),
                nbu(2013, "08", "1.2", "PCCP_"),
                nbu(2013, "09", "-0.3", "PCCP_"),

                // 2014
                nbu(2014, "05", "11.7", "PCCP_"),
                nbu(2014, "04", "16.2", "PCCP_"),
                nbu(2014, "07", "24.5", "PCCP_"),
                nbu(2014, "06", "16.5", "PCCP_"),
                nbu(2014, "01", "12.2", "PCCP_"),
                nbu(2014, "12", "24.5", "DTPY_"),
                nbu(2014, "Total", "12.1", "PCCP_"),
                nbu(2014, "11", "14", "DTPY_"),
                nbu(2014, "03", "2", "PCCP_"),
                nbu(2014, "10", "4.7", "DTPY_"),
                nbu(2014, "02", "16.7", "PCCP_"),
                nbu(2014, "09", "10.7", "PCCP_"),
                nbu(2014, "08", "0.9", "PCCP_"),
                nbu(2014, "Total", "24.9", "DTPY_"),
                nbu(2014, "10", "3.2", "PCCP_"),
                nbu(2014, "09", "24.8", "DTPY_"),
                nbu(2014, "08", "2.4", "DTPY_"),
                nbu(2014, "07", "41.6", "DTPY_"),
                nbu(2014, "06", "30", "DTPY_"),
                nbu(2014, "05", "27.9", "DTPY_"),
                nbu(2014, "04", "34.3", "DTPY_"),
                nbu(2014, "03", "14.5", "DTPY_"),
                nbu(2014, "12", "11.4", "PCCP_"),
                nbu(2014, "02", "25.9", "DTPY_"),
                nbu(2014, "11", "6.7", "PCCP_"),
                nbu(2014, "01", "24.8", "DTPY_"),

                // 2015
                nbu(2015, "08", "7", "DTPY_"),
                nbu(2015, "09", "37.9", "DTPY_"),
                nbu(2015, "01", "41.5", "DTPY_"),
                nbu(2015, "02", "22.7", "DTPY_"),
                nbu(2015, "03", "35", "DTPY_"),
                nbu(2015, "04", "103", "DTPY_"),
                nbu(2015, "05", "36", "DTPY_"),
                nbu(2015, "06", "29.1", "DTPY_"),
                nbu(2015, "09", "42.7", "PCCP_"),
                nbu(2015, "07", "20.4", "DTPY_"),
                nbu(2015, "Total", "43.3", "DTPY_"),
                nbu(2015, "12", "38.6", "PCCP_"),
                nbu(2015, "Total", "48.7", "PCCP_"),
                nbu(2015, "11", "24.3", "PCCP_"),
                nbu(2015, "10", "17.9", "PCCP_"),
                nbu(2015, "11", "23.3", "DTPY_"),
                nbu(2015, "12", "31.4", "DTPY_"),
                nbu(2015, "08", "5.9", "PCCP_"),
                nbu(2015, "07", "36.8", "PCCP_"),
                nbu(2015, "06", "37.6", "PCCP_"),
                nbu(2015, "05", "45.9", "PCCP_"),
                nbu(2015, "04", "115.8", "PCCP_"),
                nbu(2015, "03", "33.1", "PCCP_"),
                nbu(2015, "02", "33.2", "PCCP_"),
                nbu(2015, "10", "24.2", "DTPY_"),
                nbu(2015, "01", "45.9", "PCCP_"),

                // 2016
                nbu(2016, "02", "12.6", "PCCP_"),
                nbu(2016, "03", "16.1", "PCCP_"),
                nbu(2016, "04", "35.1", "PCCP_"),
                nbu(2016, "05", "9.4", "PCCP_"),
                nbu(2016, "06", "11.7", "PCCP_"),
                nbu(2016, "07", "6.5", "PCCP_"),
                nbu(2016, "08", "3.9", "PCCP_"),
                nbu(2016, "09", "12.2", "PCCP_"),
                nbu(2016, "01", "9", "PCCP_"),
                nbu(2016, "03", "5.5", "DTPY_"),
                nbu(2016, "Total", "12.4", "DTPY_"),
                nbu(2016, "04", "47.2", "DTPY_"),
                nbu(2016, "01", "3.3", "DTPY_"),
                nbu(2016, "02", "22.5", "DTPY_"),
                nbu(2016, "07", "11.4", "DTPY_"),
                nbu(2016, "08", "4", "DTPY_"),
                nbu(2016, "Total", "13.9", "PCCP_"),
                nbu(2016, "05", "4.2", "DTPY_"),
                nbu(2016, "06", "7.8", "DTPY_"),
                nbu(2016, "09", "4.5", "DTPY_"),
                nbu(2016, "10", "13.7", "DTPY_"),
                nbu(2016, "10", "16.5", "PCCP_"),
                nbu(2016, "11", "11", "DTPY_"),
                nbu(2016, "11", "13.1", "PCCP_"),
                nbu(2016, "12", "10.3", "PCCP_"),
                nbu(2016, "12", "5.8", "DTPY_"),

                // 2017
                nbu(2017, "12", "7.6", "DTPY_"),
                nbu(2017, "11", "17.3", "DTPY_"),
                nbu(2017, "10", "14.9", "DTPY_"),
                nbu(2017, "Total", "14.4", "PCCP_"),
                nbu(2017, "01", "12.9", "PCCP_"),
                nbu(2017, "02", "26.2", "PCCP_"),
                nbu(2017, "05", "2.9", "PCCP_"),
                nbu(2017, "06", "6.2", "PCCP_"),
                nbu(2017, "03", "2.4", "PCCP_"),
                nbu(2017, "04", "26.7", "PCCP_"),
                nbu(2017, "09", "4.3", "PCCP_"),
                nbu(2017, "07", "14.2", "PCCP_"),
                nbu(2017, "Total", "13.7", "DTPY_"),
                nbu(2017, "08", "8.7", "PCCP_"),
                nbu(2017, "01", "17.7", "DTPY_"),
                nbu(2017, "12", "5.4", "PCCP_"),
                nbu(2017, "10", "11.9", "PCCP_"),
                nbu(2017, "11", "13.6", "PCCP_"),
                nbu(2017, "05", "3.1", "DTPY_"),
                nbu(2017, "04", "10.6", "DTPY_"),
                nbu(2017, "03", "0.9", "DTPY_"),
                nbu(2017, "02", "20.7", "DTPY_"),
                nbu(2017, "09", "4.5", "DTPY_"),
                nbu(2017, "08", "9.1", "DTPY_"),
                nbu(2017, "07", "16.7", "DTPY_"),
                nbu(2017, "06", "7.5", "DTPY_"),

                // 2018
                nbu(2018, "08", "15.1", "DTPY_"),
                nbu(2018, "07", "12.9", "DTPY_"),
                nbu(2018, "09", "4.4", "DTPY_"),
                nbu(2018, "04", "10.6", "DTPY_"),
                nbu(2018, "03", "2", "DTPY_"),
                nbu(2018, "06", "8.9", "DTPY_"),
                nbu(2018, "05", "6.8", "DTPY_"),
                nbu(2018, "Total", "10.9", "PCCP_"),
                nbu(2018, "10", "14.6", "PCCP_"),
                nbu(2018, "02", "17.9", "DTPY_"),
                nbu(2018, "01", "7.8", "DTPY_"),
                nbu(2018, "Total", "9.8", "DTPY_"),
                nbu(2018, "12", "9.5", "PCCP_"),
                nbu(2018, "11", "15.3", "PCCP_"),
                nbu(2018, "07", "15.7", "PCCP_"),
                nbu(2018, "06", "8.8", "PCCP_"),
                nbu(2018, "05", "6.1", "PCCP_"),
                nbu(2018, "04", "6.8", "PCCP_"),
                nbu(2018, "09", "4.4", "PCCP_"),
                nbu(2018, "08", "11", "PCCP_"),
                nbu(2018, "11", "13", "DTPY_"),
                nbu(2018, "10", "13.4", "DTPY_"),
                nbu(2018, "12", "11", "DTPY_"),
                nbu(2018, "03", "1.8", "PCCP_"),
                nbu(2018, "02", "18.5", "PCCP_"),
                nbu(2018, "01", "11.1", "PCCP_"),

                // 2019
                nbu(2019, "02", "15.6", "PCCP_"),
                nbu(2019, "01", "8", "PCCP_"),
                nbu(2019, "04", "8", "PCCP_"),
                nbu(2019, "03", "0.2", "PCCP_"),
                nbu(2019, "09", "2.4", "PCCP_"),
                nbu(2019, "06", "6.7", "PCCP_"),
                nbu(2019, "05", "2.9", "PCCP_"),
                nbu(2019, "08", "15.5", "PCCP_"),
                nbu(2019, "07", "4.1", "PCCP_"),
                nbu(2019, "11", "8.8", "DTPY_"),
                nbu(2019, "12", "7.8", "DTPY_"),
                nbu(2019, "10", "13.5", "DTPY_"),
                nbu(2019, "Total", "4.1", "DTPY_"),
                nbu(2019, "12", "9.8", "PCCP_"),
                nbu(2019, "11", "11.1", "PCCP_"),
                nbu(2019, "10", "13.4", "PCCP_"),
                nbu(2019, "08", "11.8", "DTPY_"),
                nbu(2019, "09", "-0.1", "DTPY_"),
                nbu(2019, "06", "3.8", "DTPY_"),
                nbu(2019, "07", "-2.4", "DTPY_"),
                nbu(2019, "04", "-1.9", "DTPY_"),
                nbu(2019, "05", "-0.2", "DTPY_"),
                nbu(2019, "02", "13", "DTPY_"),
                nbu(2019, "Total", "7.9", "PCCP_"),
                nbu(2019, "03", "-2.3", "DTPY_"),
                nbu(2019, "01", "4.8", "DTPY_"),

                // 2020
                nbu(2020, "Total", "2.7", "PCCP_"),
                nbu(2020, "11", "3.7", "DTPY_"),
                nbu(2020, "12", "6", "DTPY_"),
                nbu(2020, "01", "2.7", "PCCP_"),
                nbu(2020, "02", "10.7", "PCCP_"),
                nbu(2020, "10", "13.9", "DTPY_"),
                nbu(2020, "07", "-1.9", "PCCP_"),
                nbu(2020, "08", "6.5", "PCCP_"),
                nbu(2020, "09", "-1.8", "PCCP_"),
                nbu(2020, "03", "-4.6", "PCCP_"),
                nbu(2020, "04", "-3", "PCCP_"),
                nbu(2020, "05", "-0.7", "PCCP_"),
                nbu(2020, "06", "5.3", "PCCP_"),
                nbu(2020, "08", "4.1", "DTPY_"),
                nbu(2020, "09", "0.1", "DTPY_"),
                nbu(2020, "06", "7.7", "DTPY_"),
                nbu(2020, "07", "2.7", "DTPY_"),
                nbu(2020, "04", "13.6", "DTPY_"),
                nbu(2020, "05", "0.5", "DTPY_"),
                nbu(2020, "02", "9.2", "DTPY_"),
                nbu(2020, "03", "-7.3", "DTPY_"),
                nbu(2020, "10", "13.6", "PCCP_"),
                nbu(2020, "01", "4.9", "DTPY_"),
                nbu(2020, "11", "5.9", "PCCP_"),
                nbu(2020, "12", "6.4", "PCCP_"),
                nbu(2020, "Total", "5", "DTPY_"),

                // 2021
                nbu(2021, "02", "9.4", "DTPY_"),
                nbu(2021, "01", "12.7", "DTPY_"),
                nbu(2021, "09", "5", "DTPY_"),
                nbu(2021, "08", "5.2", "PCCP_"),
                nbu(2021, "08", "7.4", "DTPY_"),
                nbu(2021, "07", "11.1", "DTPY_"),
                nbu(2021, "09", "3.3", "PCCP_"),
                nbu(2021, "06", "6.6", "PCCP_"),
                nbu(2021, "06", "6.1", "DTPY_"),
                nbu(2021, "05", "4.2", "DTPY_"),
                nbu(2021, "07", "10", "PCCP_"),
                nbu(2021, "04", "23.2", "PCCP_"),
                nbu(2021, "04", "9.8", "DTPY_"),
                nbu(2021, "05", "2.9", "PCCP_"),
                nbu(2021, "03", "-3.5", "DTPY_"),
                nbu(2021, "Total", "9.4", "PCCP_"),
                nbu(2021, "11", "6.1", "PCCP_"),
                nbu(2021, "12", "6.5", "PCCP_"),
                nbu(2021, "10", "15.3", "PCCP_"),
                nbu(2021, "12", "9.1", "DTPY_"),
                nbu(2021, "11", "9", "DTPY_"),
                nbu(2021, "10", "17", "DTPY_"),
                nbu(2021, "02", "9.8", "PCCP_"),
                nbu(2021, "03", "-4.5", "PCCP_"),
                nbu(2021, "01", "10.8", "PCCP_"),
                nbu(2021, "Total", "10", "DTPY_"),

                // 2022
                nbu(2022, "Total", "20.2", "PCCP_"),
                nbu(2022, "04", "5.1", "PCCP_"),
                nbu(2022, "03", "-2.7", "PCCP_"),
                nbu(2022, "02", "17.4", "PCCP_"),
                nbu(2022, "01", "26.6", "PCCP_"),
                nbu(2022, "01", "34.4", "DTPY_"),
                nbu(2022, "03", "2.4", "DTPY_"),
                nbu(2022, "02", "22.7", "DTPY_"),
                nbu(2022, "05", "26.5", "DTPY_"),
                nbu(2022, "04", "6", "DTPY_"),
                nbu(2022, "07", "42.9", "DTPY_"),
                nbu(2022, "06", "19.9", "DTPY_"),
                nbu(2022, "09", "15.9", "DTPY_"),
                nbu(2022, "08", "13.4", "DTPY_"),
                nbu(2022, "Total", "26.6", "DTPY_"),
                nbu(2022, "12", "14", "PCCP_"),
                nbu(2022, "11", "16.1", "PCCP_"),
                nbu(2022, "10", "14.1", "PCCP_"),
                nbu(2022, "10", "9.8", "DTPY_"),
                nbu(2022, "09", "10.9", "PCCP_"),
                nbu(2022, "08", "10.9", "PCCP_"),
                nbu(2022, "12", "17.8", "DTPY_"),
                nbu(2022, "11", "22.5", "DTPY_"),
                nbu(2022, "07", "31.8", "PCCP_"),
                nbu(2022, "06", "14.5", "PCCP_"),
                nbu(2022, "05", "16.1", "PCCP_"),

                // 2023
                nbu(2023, "Total", "12.9", "PCCP_"),
                nbu(2023, "10", "12.8", "DTPY_"),
                nbu(2023, "11", "13", "DTPY_"),
                nbu(2023, "01", "14.7", "PCCP_"),
                nbu(2023, "03", "-0.5", "PCCP_"),
                nbu(2023, "02", "14.6", "PCCP_"),
                nbu(2023, "05", "12.7", "PCCP_"),
                nbu(2023, "12", "11.3", "DTPY_"),
                nbu(2023, "04", "10", "PCCP_"),
                nbu(2023, "07", "12.1", "PCCP_"),
                nbu(2023, "06", "12.8", "PCCP_"),
                nbu(2023, "09", "7.3", "PCCP_"),
                nbu(2023, "08", "7.8", "PCCP_"),
                nbu(2023, "Total", "5.1", "DTPY_"),
                nbu(2023, "07", "3.2", "DTPY_"),
                nbu(2023, "08", "1.5", "DTPY_"),
                nbu(2023, "05", "0.7", "DTPY_"),
                nbu(2023, "06", "8.7", "DTPY_"),
                nbu(2023, "09", "-1.1", "DTPY_"),
                nbu(2023, "10", "10.7", "PCCP_"),
                nbu(2023, "12", "15.6", "PCCP_"),
                nbu(2023, "11", "18.5", "PCCP_"),
                nbu(2023, "03", "-6.3", "DTPY_"),
                nbu(2023, "04", "12.8", "DTPY_"),
                nbu(2023, "01", "4", "DTPY_"),
                nbu(2023, "02", "9.6", "DTPY_"),

                // 2024
                nbu(2024, "02", "13.2", "DTPY_"),
                nbu(2024, "03", "-4.3", "DTPY_"),
                nbu(2024, "04", "18.9", "DTPY_"),
                nbu(2024, "05", "2.1", "DTPY_"),
                nbu(2024, "01", "14.1", "DTPY_"),
                nbu(2024, "09", "-1.3", "PCCP_"),
                nbu(2024, "07", "7.2", "PCCP_"),
                nbu(2024, "08", "2.5", "PCCP_"),
                nbu(2024, "06", "13.2", "DTPY_"),
                nbu(2024, "07", "7.1", "DTPY_"),
                nbu(2024, "08", "9.1", "DTPY_"),
                nbu(2024, "09", "1", "DTPY_"),
                nbu(2024, "12", "9.1", "PCCP_"),
                nbu(2024, "10", "11.9", "PCCP_"),
                nbu(2024, "11", "11.6", "PCCP_"),
                nbu(2024, "Total", "6.5", "PCCP_"),
                nbu(2024, "10", "12", "DTPY_"),
                nbu(2024, "11", "13.2", "DTPY_"),
                nbu(2024, "12", "9.7", "DTPY_"),
                nbu(2024, "Total", "12", "DTPY_"),
                nbu(2024, "01", "4.9", "PCCP_"),
                nbu(2024, "02", "9.1", "PCCP_"),
                nbu(2024, "05", "0", "PCCP_"),
                nbu(2024, "06", "10.7", "PCCP_"),
                nbu(2024, "03", "-5.5", "PCCP_"),
                nbu(2024, "04", "16.4", "PCCP_"),

                // 2025
                nbu(2025, "03", "-5", "PCCP_"),
                nbu(2025, "02", "17.7", "PCCP_"),
                nbu(2025, "01", "17.4", "PCCP_"),
                nbu(2025, "07", "7.2", "PCCP_"),
                nbu(2025, "11", "13.5", "DTPY_"),
                nbu(2025, "06", "11.7", "PCCP_"),
                nbu(2025, "10", "14.4", "DTPY_"),
                nbu(2025, "05", "2", "PCCP_"),
                nbu(2025, "12", "9.8", "DTPY_"),
                nbu(2025, "04", "8.9", "PCCP_"),
                nbu(2025, "Total", "12.7", "PCCP_"),
                nbu(2025, "08", "12", "DTPY_"),
                nbu(2025, "10", "13", "PCCP_"),
                nbu(2025, "07", "6.1", "DTPY_"),
                nbu(2025, "09", "-0.6", "DTPY_"),
                nbu(2025, "04", "2.3", "DTPY_"),
                nbu(2025, "03", "-6.1", "DTPY_"),
                nbu(2025, "06", "6", "DTPY_"),
                nbu(2025, "12", "11.6", "PCCP_"),
                nbu(2025, "05", "1.4", "DTPY_"),
                nbu(2025, "11", "14.5", "PCCP_"),
                nbu(2025, "Total", "8", "DTPY_"),
                nbu(2025, "02", "17.3", "DTPY_"),
                nbu(2025, "01", "10.2", "DTPY_"),
                nbu(2025, "09", "0.6", "PCCP_"),
                nbu(2025, "08", "17.1", "PCCP_")
        );

        int count = nbuYearlyInflationService.upsertYearlyRecords(records);
        log.info("Seeded {} NBU yearly inflation records.", count);
    }

    private void seedWorldBankYearly() {
        if (worldBankInflationRepository.count() > 0) {
            log.info("World Bank inflation table already populated. Skipping seed.");
            return;
        }

        List<WorldBankInflation> records = List.of(
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2006, "2.7738"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2007, "2.5107"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2008, "4.1528"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2009, "0.5063"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2010, "1.5255"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2011, "3.2894"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2012, "2.5974"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2013, "1.22"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2014, "0.1981"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2015, "-0.1046"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2016, "0.1488"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2017, "1.3797"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2018, "1.7036"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2019, "1.4457"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2020, "0.2191"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2021, "2.5257"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2022, "8.5469"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2023, "5.9464"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2024, "2.2565"),
                wb("XC", "Euro area", Currency.EUR, "FP.CPI.TOTL.ZG", 2025, "2.4661")
        );

        worldBankInflationRepository.saveAll(records);
        log.info("Seeded {} World Bank inflation records.", records.size());
    }

    private static StatBureauYearlyInflation sb(int year, Currency currency, String rate) {
        return new StatBureauYearlyInflation(year, currency, new BigDecimal(rate));
    }


    private static NbuYearlyInflation nbu(int year, String mcrd081, String rate, String tzep) {
        NbuYearlyInflation entity = new NbuYearlyInflation();
        entity.setInflationYear(year);
        entity.setDescription("Індекс споживчих цін");
        entity.setMcrd081(mcrd081);
        entity.setRatePercent(new BigDecimal(rate).setScale(4, RoundingMode.HALF_EVEN));
        entity.setTzep(tzep);
        return entity;
    }

    private static WorldBankInflation wb(
            String countryCode, String countryName, Currency currency,
            String indicatorId, int year, String rate) {
        WorldBankInflation entity = new WorldBankInflation();
        entity.setCountryCode(countryCode);
        entity.setCountryName(countryName);
        entity.setCurrency(currency);
        entity.setIndicatorCode(indicatorId);
        entity.setInflationYear(year);
        entity.setRatePercent(new BigDecimal(rate).setScale(4, RoundingMode.HALF_EVEN));
        return entity;
    }
}