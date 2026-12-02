package com.manypost.telegram.port;

public interface ReportTrigger {

    String sendReportNow();

    default String sendLowViewInsightsNow() {
        return "Low-view insights service is not available.";
    }
}
