package com.dnu.sfm.util;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;


public class BootstrapInflationAnalysis {

    /**
     * Клас для збереження та виведення результатів аналізу.
     */
    public record BootstrapReport(
            double sampleMean,
            double standardError,
            double lowerBound,
            double upperBound,
            double confidenceLevel,
            int iterations,
            int sampleSize
    ) {
        @Override
        public String toString() {
            return String.format(
                    """
                            Розмір вибірки (n): %d
                            Кількість ітерацій (B): %,d
                            Вибіркове середнє: %.2f%%
                            Стандартна похибка (SE): %.2f%%
                            Перцентильний довірчий інтервал (%.1f%%): [%.2f%%, %.2f%%]""",
                    sampleSize,
                    iterations,
                    sampleMean,
                    standardError,
                    confidenceLevel * 100,
                    lowerBound,
                    upperBound
            );
        }
    }

    /**
     * Виконує бутстрап Монте-Карло для оцінки середнього та побудови довірчого інтервалу.
     *
     * @param historicalData  масив спостережень річної інфляції (у відсотках)
     * @param iterations      кількість повторних вибірок B (наприклад, 100_000)
     * @param confidenceLevel рівень довіри (наприклад, 0.95 для 95% інтервалу)
     * @return звіт із точковими та інтервальними оцінками
     */
    public static BootstrapReport analyze(double[] historicalData, int iterations, double confidenceLevel) {
        if (historicalData == null || historicalData.length == 0) {
            throw new IllegalArgumentException("Вибірка не може бути порожньою.");
        }
        if (iterations <= 0) {
            throw new IllegalArgumentException("Кількість ітерацій має бути > 0.");
        }
        if (confidenceLevel <= 0.0 || confidenceLevel >= 1.0) {
            throw new IllegalArgumentException("Рівень довіри має належати інтервалу (0, 1).");
        }

        int n = historicalData.length;
        double[] bootstrapMeans = new double[iterations];
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        // 1. Генерація B бутстрап-вибірок розміром n з поверненням
        for (int i = 0; i < iterations; i++) {
            double currentSum = 0.0;
            for (int j = 0; j < n; j++) {
                int randomIndex = rng.nextInt(n);
                currentSum += historicalData[randomIndex];
            }
            bootstrapMeans[i] = currentSum / n;
        }

        // 2. Сортування для отримання емпіричних квантилів (Percentile Bootstrap)
        Arrays.sort(bootstrapMeans);

        // 3. Знаходження квантилів: alpha/2 зліва та (1 - alpha/2) справа
        double alpha = 1.0 - confidenceLevel;
        int lowerIdx = Math.max(0, (int) Math.floor((alpha / 2.0) * iterations));
        int upperIdx = Math.min(iterations - 1, (int) Math.ceil((1.0 - (alpha / 2.0)) * iterations) - 1);

        double lowerBound = bootstrapMeans[lowerIdx];
        double upperBound = bootstrapMeans[upperIdx];

        // 4. Розрахунок середнього початкової вибірки
        double sampleSum = 0.0;
        for (double val : historicalData) {
            sampleSum += val;
        }
        double sampleMean = sampleSum / n;

        // 5. Розрахунок стандартної похибки (SE) як вибіркового СВ масиву bootstrapMeans
        double sumDiffSquares = 0.0;
        for (double meanVal : bootstrapMeans) {
            double diff = meanVal - sampleMean;
            sumDiffSquares += diff * diff;
        }
        double standardError = Math.sqrt(sumDiffSquares / (iterations - 1));

        return new BootstrapReport(
                sampleMean,
                standardError,
                lowerBound,
                upperBound,
                confidenceLevel,
                iterations,
                n
        );
    }

    public static void main(String[] args) {
        double[] historicalInflation = {
                16.6, 22.3, 12.3, 9.1, 4.6, -0.2, 0.5, 24.9, 43.3, 12.4,
                13.7, 9.8, 4.1, 5.00, 10.00, 26.6, 5.1, 12.00, 12.00
        };

        // Розрахунок для 100_000 бутстрап-вибірок і 95% довірчого інтервалу
        BootstrapReport report = analyze(historicalInflation, 100_000, 0.95);

        System.out.println("=== РЕЗУЛЬТАТ БУТСТРАП-АНАЛІЗУ ===");
        System.out.println(report);
    }
}