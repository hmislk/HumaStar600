package org.carecode.lims.mw;

import com.google.gson.Gson;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import org.apache.logging.log4j.Logger;
import org.carecode.lims.libraries.ResultsRecord;
import org.carecode.lims.libraries.PatientRecord;
import org.carecode.lims.libraries.MiddlewareSettings;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.carecode.lims.libraries.DataBundle;
import java.util.ArrayList;
import java.util.List;

public class LISCommunicator {

    private final Logger logger;
    private static final Gson gson = new Gson();
    private final MiddlewareSettings middlewareSettings;

    public LISCommunicator(Logger logger, MiddlewareSettings settings) {
        this.logger = logger;
        this.middlewareSettings = settings;
    }

    public void sendWorkingListToAnalyzer(String sampleId) {
        try {
            logger.info("Starting working list query for HumaStar600 sample ID: " + sampleId);

            // Step 1: Query LIMS for patient and test data
            WorkingListData workingListData = queryLIMSForWorkingList(sampleId);

            System.out.println("workingListData = " + workingListData.patientId);
            
            if (workingListData == null) {
                logger.warn("No working list data found for sample ID: " + sampleId + " - sending empty response");
                HumaStar600.sendEmptyWorkingListResponse();
                return;
            }

            // Step 2: Send ASTM working list response to HumaStar600
            logger.info("Sending working list response to HumaStar600 for sample: " + sampleId);
            HumaStar600.sendWorkingListResponse(workingListData);

        } catch (Exception e) {
            logger.error("Error sending working list to HumaStar600 for sample: " + sampleId, e);
            // Send empty response to prevent analyzer timeout
            try {
                HumaStar600.sendEmptyWorkingListResponse();
            } catch (Exception ex) {
                logger.error("Failed to send empty working list response to HumaStar600", ex);
            }
        }
    }

    public Map<String, String> parseQueryParams(String query) {
        Map<String, String> params = new HashMap<>();
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int idx = pair.indexOf("=");
            if (idx != -1) {
                params.put(pair.substring(0, idx), pair.substring(idx + 1));
            }
        }
        return params;
    }

    public Map<String, String> parseIonData(Map<String, String> params, String ion) {
        Map<String, String> ionData = new HashMap<>();
        String prefix = "ionData[" + ion + "]";
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                try {
                    String keySegment = entry.getKey().substring(entry.getKey().indexOf('['), entry.getKey().lastIndexOf(']') + 1);
                    String subKey = keySegment.replaceAll("\\[|\\]", "").replace(ion, "").replaceAll("^\\.", "");
                    if (!subKey.isEmpty()) {
                        ionData.put(subKey, entry.getValue());
                    }
                } catch (StringIndexOutOfBoundsException e) {
                    logger.error("Error parsing ion data for key: " + entry.getKey(), e);
                }
            }
        }
        return ionData;
    }

    // Method to extract ion-specific data
    public Map<String, String> parseIonData(Map<String, String> params, String ion, boolean otherMethod) {
        Map<String, String> ionData = new HashMap<>();
        String prefix = "ionData[" + ion + "]";
        params.forEach((key, value) -> {
            if (key.startsWith(prefix)) {
                try {
                    String subKey = key.substring(key.indexOf('['), key.lastIndexOf(']') + 1);
                    subKey = subKey.replaceAll("\\[|\\]", "").replace(ion, "").replaceAll("^\\.", ""); // Remove leading dots if any
                    if (!subKey.isEmpty()) {
                        ionData.put(subKey, value);
                    }
                } catch (StringIndexOutOfBoundsException e) {
                    logger.error("Error parsing ion data for key: " + key, e);
                }
            }
        });
        return ionData;
    }

    public DataBundle createDataBundleFromParams(Map<String, String> params) {
        DataBundle pdb = new DataBundle();
        pdb.setMiddlewareSettings(middlewareSettings);
        PatientRecord patientRecord = new PatientRecord(
                0, // Assuming frameNumber as 0
                params.getOrDefault("pId", "Unknown"), // Default patient ID if not provided
                null, // additionalId not provided
                "Unknown Patient", // Default patient name
                null, // patientSecondName not provided
                null, // patientSex not provided
                null, // race not provided
                null, // dob not provided
                null, // patientAddress not provided
                null, // patientPhoneNumber not provided
                null // attendingDoctor not provided
        );
        pdb.setPatientRecord(patientRecord);
        logger.info("Patient record created for patient ID: " + patientRecord.getPatientId());

        // Decoding URL-encoded keys and rebuilding the map with decoded keys
        Map<String, String> decodedParams = new HashMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            try {
                String decodedKey = URLDecoder.decode(entry.getKey(), StandardCharsets.UTF_8.name());
                decodedParams.put(decodedKey, entry.getValue());
            } catch (Exception e) {
                logger.error("Error decoding parameter key: " + entry.getKey(), e);
            }
        }

        // List of expected ions based on your data structure
        String[] expectedIons = {"Na", "K", "Cl", "Ca"};
        for (String ion : expectedIons) {
            logger.debug("Checking ion: " + ion);
            if (decodedParams.containsKey("ionData[" + ion + "][ion]")) {
                Map<String, String> ionData = parseIonData(decodedParams, ion);
                if (!ionData.isEmpty()) {
                    logger.debug("Ion data for " + ion + ": " + ionData);
                    ResultsRecord resultsRecord = new ResultsRecord(
                            0, // frameNumber
                            ion, // Test Code
                            ionData.getOrDefault("conc", "0"), // Result Value
                            Double.parseDouble(ionData.getOrDefault("min", "0")), // Minimum Value
                            Double.parseDouble(ionData.getOrDefault("max", "0")), // Maximum Value
                            ionData.getOrDefault("flag", ""), // Flag
                            ionData.getOrDefault("sampleType", ""), // Sample Type
                            ionData.getOrDefault("strUnits", ""), // Result Units
                            null, // Result DateTime
                            null, // Instrument Name
                            params.get("pId") // Sample ID
                    );
                    pdb.getResultsRecords().add(resultsRecord);
                } else {
                    logger.warn("No data found for ion: " + ion);
                }
            } else {
                logger.warn("Data for ion " + ion + " is not present in parameters.");
            }
        }

        logger.info("Total Result Records Created: " + pdb.getResultsRecords().size());
        return pdb;
    }

    public void pushResults(DataBundle dataBundle) {
        String pushResultsEndpoint = null;
        String jsonInputString = null;

        try {
            pushResultsEndpoint = middlewareSettings.getLimsSettings().getLimsServerBaseUrl() + "/test_results";
            logger.info("=== LIMS Communication Debug Info ===");
            logger.info("LIMS URL: " + pushResultsEndpoint);
            logger.info("HTTP Method: POST");
            logger.info("Content-Type: application/json");

            // Convert DataBundle to JSON and log it
            jsonInputString = gson.toJson(dataBundle);
            logger.info("=== JSON Payload Being Sent ===");
            logger.info(jsonInputString);
            logger.info("=== JSON Payload Length: " + jsonInputString.length() + " bytes ===");

            // Log individual components for easier debugging
            logger.info("=== DataBundle Components ===");
            if (dataBundle.getPatientRecord() != null) {
                PatientRecord pr = dataBundle.getPatientRecord();
                logger.info("Patient ID: " + pr.getPatientId());
                logger.info("Patient Name: " + pr.getPatientName());
                logger.info("Patient Additional ID: " + pr.getAdditionalId());
                logger.info("Patient DOB: " + pr.getDob());
                logger.info("Patient Sex: " + pr.getPatientSex());
            } else {
                logger.warn("Patient Record is NULL!");
            }

            logger.info("Number of Results: " + (dataBundle.getResultsRecords() != null ? dataBundle.getResultsRecords().size() : 0));
            if (dataBundle.getResultsRecords() != null) {
                for (int i = 0; i < dataBundle.getResultsRecords().size(); i++) {
                    ResultsRecord rr = dataBundle.getResultsRecords().get(i);
                    logger.info("Result " + (i+1) + ":");
                    logger.info("  Test Code: " + rr.getTestCode());
                    logger.info("  Result Value String: " + rr.getResultValueString());
                    logger.info("  Result Value (numeric): " + rr.getResultValue());
                    logger.info("  Units: " + rr.getResultUnits());
                    logger.info("  Flag: " + rr.getFlag());
                    logger.info("  Sample Type: " + rr.getSampleType());
                    logger.info("  Instrument: " + rr.getInstrumentName());
                    logger.info("  Sample ID: " + rr.getSampleId());
                    logger.info("  Result DateTime: " + rr.getResultDateTime());
                    logger.info("  Min Value: " + rr.getMinimumValue());
                    logger.info("  Max Value: " + rr.getMaximumValue());
                }
            }

            // Log middleware settings for debugging
            if (dataBundle.getMiddlewareSettings() != null) {
                logger.info("Analyzer Details Present: " + (dataBundle.getMiddlewareSettings().getAnalyzerDetails() != null));
                logger.info("LIMS Settings Present: " + (dataBundle.getMiddlewareSettings().getLimsSettings() != null));
                if (dataBundle.getMiddlewareSettings().getAnalyzerDetails() != null) {
                    logger.info("Analyzer Name: " + dataBundle.getMiddlewareSettings().getAnalyzerDetails().getAnalyzerName());
                    logger.info("Department ID: " + dataBundle.getMiddlewareSettings().getAnalyzerDetails().getDepartmentId());
                }
            }

            logger.info("=====================================");

            URL url = new URL(pushResultsEndpoint);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setDoOutput(true);

            // Log connection details
            logger.info("Establishing connection to: " + url.toString());

            try (OutputStream os = conn.getOutputStream()) {
                byte[] input = jsonInputString.getBytes("utf-8");
                os.write(input, 0, input.length);
                logger.info("Request sent successfully. Waiting for response...");
            }

            // Get response code first
            int responseCode = conn.getResponseCode();
            logger.info("HTTP Response Code: " + responseCode);

            // Handle both success and error responses
            BufferedReader in;
            if (responseCode >= 200 && responseCode < 300) {
                in = new BufferedReader(new InputStreamReader(conn.getInputStream(), "utf-8"));
                logger.info("Reading success response...");
            } else {
                in = new BufferedReader(new InputStreamReader(conn.getErrorStream(), "utf-8"));
                logger.warn("Reading error response (HTTP " + responseCode + ")...");
            }

            try {
                String inputLine;
                StringBuilder response = new StringBuilder();
                while ((inputLine = in.readLine()) != null) {
                    response.append(inputLine);
                }

                String responseBody = response.toString();
                logger.info("=== LIMS Server Response ===");
                logger.info("Response Body: " + responseBody);
                logger.info("Response Length: " + responseBody.length() + " bytes");

                // Parse and analyze the response for failure details
                if (responseBody.contains("\"status\":\"Failure\"") || responseBody.contains("\"status\":\"failure\"")) {
                    logger.warn("⚠️  LIMS returned FAILURE status!");
                    logger.warn("This usually indicates data validation issues on LIMS side");
                    logger.warn("Common causes:");
                    logger.warn("  1. Patient ID not found in LIMS");
                    logger.warn("  2. Test code not configured in LIMS");
                    logger.warn("  3. Sample ID format validation failed");
                    logger.warn("  4. Missing required fields");
                    logger.warn("  5. Analyzer not registered in LIMS");
                }

                logger.info("============================");

                // Log for Postman testing
                logger.info("=== FOR POSTMAN TESTING ===");
                logger.info("URL: " + pushResultsEndpoint);
                logger.info("Method: POST");
                logger.info("Headers: Content-Type: application/json");
                logger.info("Body (raw JSON):");
                logger.info(jsonInputString);
                logger.info("===========================");

            } finally {
                in.close();
            }

            writeResultLog(dataBundle);

        } catch (Exception e) {
            logger.error("=== LIMS Communication Error ===");
            logger.error("URL: " + pushResultsEndpoint);
            logger.error("Payload: " + jsonInputString);
            logger.error("Error Details: ", e);
            logger.error("===============================");
        }
    }

    private void writeResultLog(DataBundle dataBundle) {
        try {
            String logDir = "D:\\middlewere_logs\\humastar600_logs\\result_log";
            File dir = new File(logDir);
            if (!dir.exists()) {
                dir.mkdirs();
            }

            String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd"));
            File logFile = new File(dir, "humastar600_" + dateStr + ".txt");

            String patientName = "";
            if (dataBundle.getPatientRecord() != null && dataBundle.getPatientRecord().getPatientName() != null) {
                patientName = dataBundle.getPatientRecord().getPatientName();
            }

            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

            try (PrintWriter writer = new PrintWriter(new FileWriter(logFile, true))) {
                if (dataBundle.getResultsRecords() != null) {
                    for (ResultsRecord rr : dataBundle.getResultsRecords()) {
                        String sampleId   = rr.getSampleId()          != null ? rr.getSampleId()          : "";
                        String testCode   = rr.getTestCode()           != null ? rr.getTestCode()           : "";
                        String resultVal  = rr.getResultValueString()  != null ? rr.getResultValueString()  : String.valueOf(rr.getResultValue());
                        String unit       = rr.getResultUnits()        != null ? rr.getResultUnits()        : "";
                        writer.println(timestamp + " | " + patientName + " | " + sampleId + " | " + testCode + " | " + resultVal + " | " + unit);
                    }
                }
            }

            logger.info("Result log written: " + logFile.getAbsolutePath());

        } catch (Exception e) {
            logger.error("Failed to write result log", e);
        }
    }

    public WorkingListData queryLIMSForWorkingList(String sampleId) {
        String queryEndpoint = null;
        try {
            // Use the same pattern as MaglumiX3 - POST to test_orders_for_sample_requests
            queryEndpoint = middlewareSettings.getLimsSettings().getLimsServerBaseUrl() + "/test_orders_for_sample_requests";

            logger.info("Querying LIMS for test orders using endpoint: " + queryEndpoint);

            URL url = new URL(queryEndpoint);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setDoOutput(true);

            // Create a simple query record for the sample ID
            // Since QueryRecord might not be available, we'll create a simple JSON structure
            DataBundle queryBundle = new DataBundle();
            queryBundle.setMiddlewareSettings(middlewareSettings);

            // Create a simple query structure - we'll add to queryRecords list if it exists
            Map<String, Object> queryData = new HashMap<>();
            queryData.put("sampleId", sampleId);
            queryData.put("frameNumber", 0);

            // Convert to JSON and send
            String jsonPayload = "{\"middlewareSettings\":" + gson.toJson(middlewareSettings) +
                               ",\"queryRecords\":[{\"sampleId\":\"" + sampleId + "\",\"frameNumber\":0}]," +
                               "\"patientRecord\":null,\"resultsRecords\":[],\"orderRecords\":[]}";

            logger.info("Sending query payload: " + jsonPayload);

            // Send the request
            try (OutputStream os = conn.getOutputStream()) {
                byte[] input = jsonPayload.getBytes("utf-8");
                os.write(input, 0, input.length);
            }

            int responseCode = conn.getResponseCode();
            logger.info("LIMS query response code: " + responseCode);

            if (responseCode == 200) {
                BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(), "utf-8"));
                StringBuilder response = new StringBuilder();
                String inputLine;
                while ((inputLine = in.readLine()) != null) {
                    response.append(inputLine);
                }
                in.close();

                String responseBody = response.toString();
                logger.info("LIMS query response: " + responseBody);

                // Parse the DataBundle response and convert to WorkingListData
                return parseDataBundleToWorkingList(responseBody);

            } else {
                logger.warn("LIMS query failed with response code: " + responseCode);
                return null;
            }

        } catch (Exception e) {
            logger.error("Error querying LIMS for sample: " + sampleId + ", URL: " + queryEndpoint, e);
            return null;
        }
    }

    private WorkingListData parseDataBundleToWorkingList(String jsonResponse) {
        try {
            // Parse the DataBundle response from LIMS
            DataBundle dataBundle = gson.fromJson(jsonResponse, DataBundle.class);

            if (dataBundle == null) {
                logger.warn("Received null DataBundle from LIMS");
                return null;
            }

            WorkingListData workingList = new WorkingListData();

            // Extract patient information from DataBundle
            PatientRecord patient = dataBundle.getPatientRecord();
            if (patient != null) {
                workingList.patientId = String.valueOf(patient.getPatientId());
                workingList.patientName = patient.getPatientName();
                workingList.patientSex = patient.getPatientSex();
                workingList.dateOfBirth = patient.getDob();
            }
            
            System.out.println("patientId1 = " + patient.getPatientId());

            // Extract test orders from OrderRecords in DataBundle
            if (dataBundle.getOrderRecords() != null && !dataBundle.getOrderRecords().isEmpty()) {
                workingList.testCodes = new ArrayList<>();

                // Use reflection or try to parse as JSON since we don't have direct access to OrderRecord class
                String ordersJson = gson.toJson(dataBundle.getOrderRecords());
                logger.info("Order records JSON: " + ordersJson);

                try {
                    List<Map<String, Object>> orders = gson.fromJson(ordersJson, List.class);
                    for (Map<String, Object> order : orders) {
                        // Extract test names
                        Object testsObj = order.get("testNames");
                        if (testsObj instanceof List) {
                            List<String> tests = (List<String>) testsObj;
                            workingList.testCodes.addAll(tests);
                        }

                        // Set sample ID from order if available
                        if (workingList.sampleId == null) {
                            workingList.sampleId = (String) order.get("sampleId");
                        }
                    }
                } catch (Exception e) {
                    logger.error("Error parsing order records from JSON", e);
                }
            }

            // If no tests found in orders, check if there are default tests for HumaStar600
            if (workingList.testCodes == null || workingList.testCodes.isEmpty()) {
                workingList.testCodes = new ArrayList<>();
                workingList.testCodes.add("Glu"); // Default test for HumaStar600
            }

            logger.info("Parsed working list from DataBundle - Patient: " + workingList.patientId +
                       ", Sample: " + workingList.sampleId +
                       ", Tests: " + workingList.testCodes);

            return workingList;

        } catch (Exception e) {
            logger.error("Error parsing DataBundle response from LIMS", e);
            return null;
        }
    }

    // Inner class to hold working list data
    public static class WorkingListData {
        public String patientId;
        public String patientName;
        public String patientSex;
        public String dateOfBirth;
        public String sampleId;
        public String sampleType;
        public List<String> testCodes;

        public WorkingListData() {
            this.testCodes = new ArrayList<>();
            this.sampleType = "Serum"; // Default
            this.patientSex = "U"; // Unknown
        }
    }
}
