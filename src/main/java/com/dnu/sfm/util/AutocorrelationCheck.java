package com.dnu.sfm.util;

public class AutocorrelationCheck {

    public static void main(String[] args) {
        double[] historicalInflation = {
                16.6, 22.3, 12.3, 9.1, 4.6, -0.2, 0.5, 24.9, 43.3, 12.4,
                13.7, 9.8, 4.1, 5.00, 10.00, 26.6, 5.1, 12.00, 12.00
        };

        analyzeAutocorrelation(historicalInflation, 3);
    }

    public static void analyzeAutocorrelation(double[] data, int maxLag) {
        int n = data.length;

        // 1. Считаем среднее значение
        double sum = 0.0;
        for (double v : data) {
            sum += v;
        }
        double mean = sum / n;

        // 2. Считаем знаменатель (общую сумму квадратов отклонений)
        double denominator = 0.0;
        for (double v : data) {
            denominator += Math.pow(v - mean, 2);
        }

        // Порог статистической значимости (95% доверительный интервал для белого шума)
        double significanceThreshold = 1.96 / Math.sqrt(n);

        System.out.printf("Порог значимости для n=%d: ±%.3f%n%n", n, significanceThreshold);

        // 3. Считаем автокорреляцию для каждого лага k
        for (int k = 1; k <= maxLag; k++) {
            double numerator = 0.0;
            for (int t = k; t < n; t++) {
                numerator += (data[t] - mean) * (data[t - k] - mean);
            }
            double acf = numerator / denominator;
            boolean isSignificant = Math.abs(acf) > significanceThreshold;

            System.out.printf("Лаг %d: r_%d = %+.3f  -> %s%n",
                    k, k, acf, isSignificant ? "ЗНАЧИМА (есть инерция)" : "незначима (похоже на случайность)");
        }
    }
}
