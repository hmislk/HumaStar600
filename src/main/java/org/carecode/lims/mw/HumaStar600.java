// ChatGPT contribution: Production middleware for HumaStar600
package org.carecode.lims.mw;

import com.fazecast.jSerialComm.SerialPort;
import com.google.gson.Gson;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.fazecast.jSerialComm.SerialPort;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.carecode.lims.libraries.*;
import org.carecode.lims.mw.LISCommunicator.WorkingListData;

public class HumaStar600 {

    // Serial Port object
    private static SerialPort analyzerPort;

    // Analyzer settings (based on HumaStar600 default configuration)
    private static final int BAUD_RATE = 38400;  // Updated to match analyzer default
    private static final int DATA_BITS = 8;
    private static final int STOP_BITS = SerialPort.ONE_STOP_BIT;
    private static final int PARITY = SerialPort.ODD_PARITY;

    // Timing settings (in milliseconds)
    private static final int QUERY_TIMEOUT = 3000;
    private static final int RETRY_WAIT_TIME = 3000;
    private static final int TIME_BETWEEN_MESSAGES = 100;

    // Buffer and encoding
    private static final int READ_BUFFER_SIZE = 1024;
    private static final Charset ENCODING = StandardCharsets.ISO_8859_1; // or US_ASCII if safer

    // Control characters (ASTM framing)
    public static final char ENQ = 0x05;
    public static final char ACK = 0x06;
    public static final char NAK = 0x15;
    public static final char STX = 0x02;
    public static final char ETX = 0x03;
    public static final char EOT = 0x04;
    public static final char CR = 0x0D;
    public static final char LF = 0x0A;

    // Message assembly buffer
    private static final StringBuilder partialMessageBuffer = new StringBuilder();

    // Add any shared flags or state trackers here
    private static volatile boolean receivingMessage = false;

    public static final Logger logger = LogManager.getLogger("HumaStar600Logger");
    public static MiddlewareSettings middlewareSettings;
    public static LISCommunicator limsUtils;
    public static boolean testingLis = false;

    private static PatientRecord currentPatient;
    private static String currentSampleId;
    private static List<ResultsRecord> currentResults = new ArrayList<>();

    public static void main(String[] args) {
        logger.info("HumaStar600 Middleware started at: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        loadSettings();
        if (middlewareSettings != null) {
            limsUtils = new LISCommunicator(logger, middlewareSettings);

            if (args.length > 0 && "test-connection".equals(args[0])) {
                testConnectionOnly();
                return;
            }

            listenToAnalyzer();
        } else {
            logger.error("Failed to load settings.");
        }
    }

    public static void testConnectionOnly() {
        logger.info("Running connection test only...");
        System.out.println("Running connection test only...");

        logConnectionSettings();

        analyzerPort = SerialPort.getCommPort(middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
        analyzerPort.setBaudRate(BAUD_RATE);
        analyzerPort.setNumDataBits(DATA_BITS);
        analyzerPort.setNumStopBits(STOP_BITS);
        analyzerPort.setParity(PARITY);

        if (!analyzerPort.openPort()) {
            logger.error("Failed to open serial port: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
            System.out.println("Failed to open serial port: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
            return;
        }

        logger.info("Port opened: " + analyzerPort.getSystemPortName());
        System.out.println("Port opened: " + analyzerPort.getSystemPortName());

        boolean connectionResult = testAnalyzerConnection(5000);

        if (connectionResult) {
            logger.info("Connection test SUCCESSFUL - HumaStar600 is responding correctly");
            System.out.println("Connection test SUCCESSFUL - HumaStar600 is responding correctly");
        } else {
            logger.error("Connection test FAILED - HumaStar600 is not responding");
            System.out.println("Connection test FAILED - HumaStar600 is not responding");
            System.out.println("Troubleshooting tips:");
            System.out.println("   1. Check if the analyzer is powered on");
            System.out.println("   2. Verify COM port settings in config.json (currently: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP() + ")");
            System.out.println("   3. Check cable connections");
            System.out.println("   4. Ensure no other application is using the COM port");
        }

        analyzerPort.closePort();
        logger.info("Port closed after connection test");
        System.out.println("Port closed after connection test");
    }

    public static void logConnectionSettings() {
        logger.info("=== HumaStar600 Connection Settings ===");
        logger.info("COM Port: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
        logger.info("Baud Rate: " + BAUD_RATE + " (HumaStar600 default: 38400)");
        logger.info("Data Bits: " + DATA_BITS);
        logger.info("Stop Bits: " + (STOP_BITS == SerialPort.ONE_STOP_BIT ? "1" : "2"));
        logger.info("Parity: " + (PARITY == SerialPort.ODD_PARITY ? "Odd" : PARITY == SerialPort.EVEN_PARITY ? "Even" : "None"));
        logger.info("Query Timeout: " + QUERY_TIMEOUT + "ms");
        logger.info("Retry Wait Time: " + RETRY_WAIT_TIME + "ms");
        logger.info("Time Between Messages: " + TIME_BETWEEN_MESSAGES + "ms");
        logger.info("======================================");

        System.out.println("=== HumaStar600 Connection Settings ===");
        System.out.println("COM Port: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
        System.out.println("Baud Rate: " + BAUD_RATE + " (HumaStar600 default: 38400)");
        System.out.println("Data Bits: " + DATA_BITS);
        System.out.println("Stop Bits: " + (STOP_BITS == SerialPort.ONE_STOP_BIT ? "1" : "2"));
        System.out.println("Parity: " + (PARITY == SerialPort.ODD_PARITY ? "Odd" : PARITY == SerialPort.EVEN_PARITY ? "Even" : "None"));
        System.out.println("Query Timeout: " + QUERY_TIMEOUT + "ms");
        System.out.println("Retry Wait Time: " + RETRY_WAIT_TIME + "ms");
        System.out.println("Time Between Messages: " + TIME_BETWEEN_MESSAGES + "ms");
        System.out.println("======================================");
    }

    public static void loadSettings() {
        Gson gson = new Gson();
        try (FileReader reader = new FileReader("D:\\ccmv\\settings\\HumaStar600\\config.json")) {
            middlewareSettings = gson.fromJson(reader, MiddlewareSettings.class);
            logger.info("Settings loaded from config.json");
        } catch (IOException e) {
            logger.error("Failed to load settings from config.json", e);
        }
    }

    public static void listenToAnalyzer() {
        logConnectionSettings();

        analyzerPort = SerialPort.getCommPort(middlewareSettings.getAnalyzerDetails().getAnalyzerIP());

        analyzerPort.setBaudRate(BAUD_RATE);
        analyzerPort.setNumDataBits(DATA_BITS);
        analyzerPort.setNumStopBits(STOP_BITS);
        analyzerPort.setParity(PARITY);

        if (!analyzerPort.openPort()) {
            logger.error("Failed to open serial port: " + middlewareSettings.getAnalyzerDetails().getAnalyzerIP());
            return;
        }

        logger.info("Port opened: " + analyzerPort.getSystemPortName());
        System.out.println("Port opened: " + analyzerPort.getSystemPortName());

        if (testAnalyzerConnection()) {
            logger.info("HumaStar600 Analyzer connection test passed - Ready to receive data");
            System.out.println("HumaStar600 Analyzer connection test passed - Ready to receive data");
        } else {
            logger.warn("HumaStar600 Analyzer connection test failed - Check analyzer status and cable connections");
            System.out.println("HumaStar600 Analyzer connection test failed - Check analyzer status and cable connections");
        }

        new Thread(() -> {
            byte[] buffer = new byte[READ_BUFFER_SIZE];

            while (true) {
                try {
                    int available = analyzerPort.bytesAvailable();
                    if (available > 0) {
                        int numRead = analyzerPort.readBytes(buffer, buffer.length);

                        for (int i = 0; i < numRead; i++) {
                            byte b = buffer[i];

                            // Step 1: Respond to ENQ with slight delay
                            if (b == ENQ) {
                                logger.info("📥 Received ENQ from analyzer");
                                Thread.sleep(50); // Small delay before ACK
                                sendAck();
                                continue;
                            }

                            // Step 2: Buffer character
                            partialMessageBuffer.append((char) b);

                            // Step 3: Check for ETX (end of frame) to process individual ASTM frames
                            if (b == ETX) {
                                // Extract the frame (everything after last STX up to ETX)
                                String messageContent = partialMessageBuffer.toString();
                                int lastStxIndex = messageContent.lastIndexOf(STX);

                                if (lastStxIndex != -1) {
                                    String frame = messageContent.substring(lastStxIndex + 1, messageContent.length() - 1); // exclude STX and ETX

                                    // Send ACK for this frame
                                    Thread.sleep(50); // Small delay before ACK
                                    sendAck();

                                    // Process the frame
                                    handleAstmFrame(frame);
                                }
                                continue;
                            }

                            // Step 4: If EOT, complete the message sequence
                            if (b == EOT) {
                                String fullMessage = partialMessageBuffer.toString();
                                partialMessageBuffer.setLength(0);

                                logger.info("📦 Complete ASTM sequence received (ending with EOT)");
                                logger.info("🧾 Full message: " + sanitizeAscii(fullMessage));

                                // Send final EOT acknowledgment after small delay
                                Thread.sleep(100);
                                try {
                                    analyzerPort.writeBytes(new byte[]{EOT}, 1);
                                    logger.info("Final EOT sent to analyzer to confirm sequence completion");
                                } catch (Exception e) {
                                    logger.error("Failed to send final EOT response", e);
                                }
                            }
                        }
                    }

                    Thread.sleep(TIME_BETWEEN_MESSAGES);
                } catch (Exception e) {
                    logger.error("Error while reading from serial port", e);
                }
            }
        }).start();
    }

    private static String toHexString(byte[] buffer, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(String.format("%02X ", buffer[i]));
        }
        return sb.toString().trim();
    }

    private static String sanitizeAscii(String data) {
        return data.replaceAll("[^\\x20-\\x7E\\r\\n]", ".");
    }

    private static void handleAstmFrame(String frame) {
        try {
            // Remove trailing CR, LF and checksum if present
            frame = frame.replaceAll("[\\r\\n]", "").trim();

            // Remove checksum (last 2 characters after ETX)
            if (frame.length() > 2) {
                frame = frame.substring(0, frame.length() - 2); // Remove checksum
            }

            if (frame.isEmpty()) {
                return;
            }

            // Get ASTM record type (e.g., H, P, O, R, Q, L)
            String[] fields = frame.split("\\|");
            if (fields.length < 1) {
                logger.warn("ASTM frame without valid delimiter: " + frame);
                return;
            }

            String recordType = fields[0].trim();

            // Handle sequence numbers (e.g., "1H" -> "H", "2P" -> "P")
            String baseRecordType = recordType.replaceFirst("^\\d+", "");

            logger.info("Processing ASTM record: " + recordType + " -> " + baseRecordType + " | " + String.join("|", fields));

            switch (baseRecordType) {
                case "H":
                    handleHeader(fields);
                    break;
                case "P":
                    handlePatient(fields);
                    break;
                case "O":
                    handleOrder(fields);
                    break;
                case "R":
                    handleResult(fields);
                    break;
                case "Q":
                    handleQuery(fields);
                    break;
                case "L":
                    handleTerminator(fields);
                    break;
                default:
                    logger.warn("Unhandled ASTM record type: " + recordType + " (base: " + baseRecordType + ")");
            }

        } catch (Exception e) {
            logger.error("Error handling ASTM frame: " + frame, e);
        }
    }

    private static void handleHeader(String[] fields) {
        try {
            String sender = fields.length > 4 ? fields[4] : "";
            String version = fields.length > 12 ? fields[12] : "";
            String timestamp = fields.length > 13 ? fields[13] : "";

            logger.info("ASTM Header received - Sender: " + sender + ", Version: " + version + ", Time: " + timestamp);

            // Optionally: reset session data if needed
            currentPatient = null;
            currentSampleId = null;
            currentResults.clear();

        } catch (Exception e) {
            logger.error("Error processing ASTM H (Header) record", e);
        }
    }

    private static String extractTestCode(String rawId) {
        if (rawId == null || !rawId.contains("^^^")) {
            return null;
        }
        String[] parts = rawId.split("\\^\\^\\^");
        return parts.length > 1 ? parts[1].trim() : null;
    }

    private static void handlePatient(String[] fields) {
        String patientId = fields.length > 2 ? fields[2] : "Unknown";
        
        // Debug log the patient fields
        logger.info("Patient record fields: " + String.join(" | ", fields));

        // For HumaStar600, patient name might be in field 2 (same as ID) or field 5
        String patientNameRaw = "";
        if (fields.length > 5 && !fields[5].isEmpty() && !fields[5].equals("^")) {
            patientNameRaw = fields[5];
        } else if (fields.length > 2 && !fields[2].isEmpty()) {
            // Use patient ID as name if no separate name field
            patientNameRaw = fields[2];
        } else {
            patientNameRaw = "Unknown Patient";
        }
        // Handle name parsing - split by ^ if present
        String fullName;
        if (patientNameRaw.contains("^")) {
            String[] nameParts = patientNameRaw.split("\\^");
            if (nameParts.length >= 2 && !nameParts[1].isEmpty()) {
                fullName = nameParts[1] + " " + nameParts[0]; // Last^First format
            } else if (nameParts.length >= 1 && !nameParts[0].isEmpty()) {
                fullName = nameParts[0]; // Just use first part
            } else {
                fullName = patientId; // Fallback to patient ID
            }
        } else {
            fullName = patientNameRaw; // Use as-is
        }
        logger.info("Parsed patient - ID: " + patientId + ", Name: " + fullName);

        currentPatient = new PatientRecord(
                0,
                patientId,
                null,
                fullName,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    private static void handleOrder(String[] fields) {
        currentSampleId = fields.length > 2 ? fields[2].split("\\^")[0] : "UnknownSample";
        // You may also extract specimen type from fields[15] if needed
    }

    private static void handleResult(String[] fields) {
        try {
            if (fields.length < 5) {
                logger.warn("Incomplete R record received: " + String.join("|", fields));
                return;
            }

            String testIdRaw = fields[2];        // Universal Test ID, format ^^^TESTCODE
            String resultValue = fields[3];      // Actual result (as String, might be ">10", "<2.3", etc.)
            String units = fields[4];            // Units, e.g., mmol/L

            String resultFlag = fields.length > 6 ? fields[6] : ""; // e.g., N = normal, A = abnormal
            String status = fields.length > 8 ? fields[8] : "";     // e.g., F = final
            String resultTime = fields.length > 12 ? fields[12] : null; // Format: YYYYMMDDHHMMSS

            String testCode = extractTestCode(testIdRaw);
            if (testCode == null) {
                logger.warn("Unable to extract test code from: " + testIdRaw);
                return;
            }

            // Parse numeric value from result string for proper numeric storage
            double numericValue = 0.0;
            try {
                // Handle cases like ">10", "<2.3", "91.0", etc.
                String cleanValue = resultValue.replaceAll("[><]", "").trim();
                numericValue = Double.parseDouble(cleanValue);
            } catch (NumberFormatException e) {
                logger.warn("Could not parse numeric value from: " + resultValue + ", defaulting to 0.0");
            }

            ResultsRecord resultsRecord = new ResultsRecord(
                    0, // frameNumber
                    testCode,
                    resultValue, // Keep original string value for display
                    0.0, // minValue - not provided in ASTM
                    0.0, // maxValue - not provided in ASTM
                    resultFlag, // flag (N = normal, A = abnormal)
                    "Serum", // sampleType - default
                    units, // resultUnits
                    resultTime, // resultDateTime
                    "HumaStar600", // correct instrument name
                    currentSampleId != null ? currentSampleId : "UnknownSample" // sampleId
            );

            // Set the numeric value if the ResultsRecord has a setter for it
            try {
                resultsRecord.setResultValue(numericValue);
            } catch (Exception e) {
                logger.debug("ResultsRecord may not have setResultValue method for numeric value");
            }

            logger.info("Parsed result: " + testCode + " = " + resultValue + " " + units + " (" + status + ")");
            currentResults.add(resultsRecord);

        } catch (Exception e) {
            logger.error("Error parsing R record", e);
        }
    }

    private static void handleTerminator(String[] fields) {
        // Check if this is a query sequence terminator
        if (pendingQuerySampleId != null) {
            logger.info("Processing pending query for sample ID: " + pendingQuerySampleId);

            // Process the working list query after the analyzer completes its Q sequence
            limsUtils.sendWorkingListToAnalyzer(pendingQuerySampleId);

            // Clear the pending query
            pendingQuerySampleId = null;
            return;
        }

        // Handle normal result terminator
        if (currentPatient == null || currentSampleId == null || currentResults.isEmpty()) {
            logger.warn("Skipping incomplete message (missing patient/sample/results)");
            return;
        }

        try {
            logger.info("=== PREPARING DATA BUNDLE FOR LIMS ===");
            logger.info("Current Sample ID: " + currentSampleId);
            logger.info("Current Patient: " + (currentPatient != null ? currentPatient.getPatientId() : "null"));
            logger.info("Number of Results: " + currentResults.size());

            DataBundle dataBundle = new DataBundle();
            dataBundle.setMiddlewareSettings(middlewareSettings);

            // Update patient record to use Sample ID as the primary identifier for LIMS
            if (currentPatient != null) {
                currentPatient.setPatientId(currentSampleId); // Use Sample ID as Patient ID for LIMS
                logger.info("Updated patient record to use Sample ID as Patient ID: " + currentSampleId);
            }
            dataBundle.setPatientRecord(currentPatient);

            for (ResultsRecord rr : currentResults) {
                rr.setSampleId(currentSampleId);
                dataBundle.addResultsRecord(rr);
                logger.info("Added result to bundle: " + rr.getTestCode() + " = " + rr.getResultValueString());
            }

            logger.info("Calling LIMS API to push results...");
            limsUtils.pushResults(dataBundle);
            logger.info("Result bundle pushed for sample: " + currentSampleId + " / patient: " + currentPatient.getPatientId());

        } catch (Exception e) {
            logger.error("Failed to push DataBundle to LIS", e);
        } finally {
            // Reset session
            currentPatient = null;
            currentSampleId = null;
            currentResults.clear();
        }
    }

    private static String pendingQuerySampleId = null;

    private static void handleQuery(String[] fields) {
        try {
            // ASTM Q Record - Field 3 contains the sample ID or rack ID
            // Format: PatientID^SampleID or ^SampleID or ALL
            String sampleId = "UnknownSample";

            if (fields.length > 2 && fields[2] != null && !fields[2].isEmpty()) {
                String[] idParts = fields[2].split("\\^");
                if (idParts.length == 2 && !idParts[1].isEmpty()) {
                    sampleId = idParts[1];
                } else if (!fields[2].startsWith("^")) {
                    sampleId = idParts[0];
                }
            }

            logger.info("ASTM Query received for sample ID: " + sampleId);

            // Store the sample ID for processing after the L terminator
            pendingQuerySampleId = sampleId;

        } catch (Exception e) {
            logger.error("Error handling ASTM Q record", e);
        }
    }

    public static void sendAck() {
        try {
            if (analyzerPort != null && analyzerPort.isOpen()) {
                analyzerPort.writeBytes(new byte[]{ACK}, 1);
                logger.info("ACK sent to analyzer");
            } else {
                logger.warn("Cannot send ACK — port not open");
            }
        } catch (Exception e) {
            logger.error("Failed to send ACK", e);
        }
    }

    public static void sendNak() {
        try {
            if (analyzerPort != null && analyzerPort.isOpen()) {
                analyzerPort.writeBytes(new byte[]{NAK}, 1);
                logger.info("NAK sent to analyzer");
            } else {
                logger.warn("Cannot send NAK — port not open");
            }
        } catch (Exception e) {
            logger.error("Failed to send NAK", e);
        }
    }

    public static boolean testAnalyzerConnection() {
        return testAnalyzerConnection(QUERY_TIMEOUT);
    }

    public static boolean testAnalyzerConnection(int timeoutMs) {
        if (analyzerPort == null || !analyzerPort.isOpen()) {
            logger.error("Serial port is not open. Cannot test analyzer connection.");
            return false;
        }

        logger.info("Testing analyzer connection by sending ENQ and waiting for ACK...");
        System.out.println("Testing analyzer connection by sending ENQ and waiting for ACK...");

        try {
            byte[] buffer = new byte[READ_BUFFER_SIZE];
            analyzerPort.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, timeoutMs, 0);

            // Send ENQ with detailed logging
            logger.info("Sending ENQ (0x05) to analyzer...");
            System.out.println("Sending ENQ (0x05) to analyzer...");
            int bytesWritten = analyzerPort.writeBytes(new byte[]{ENQ}, 1);
            logger.info("Bytes written: " + bytesWritten);
            System.out.println("Bytes written: " + bytesWritten);

            long startTime = System.currentTimeMillis();
            int totalBytesReceived = 0;

            while (System.currentTimeMillis() - startTime < timeoutMs) {
                int available = analyzerPort.bytesAvailable();
                if (available > 0) {
                    int numRead = analyzerPort.readBytes(buffer, Math.min(available, buffer.length));
                    totalBytesReceived += numRead;

                    // Log received bytes in hex format
                    StringBuilder hexString = new StringBuilder();
                    for (int i = 0; i < numRead; i++) {
                        hexString.append(String.format("0x%02X ", buffer[i]));
                    }
                    logger.info("Received " + numRead + " bytes: " + hexString.toString());
                    System.out.println("Received " + numRead + " bytes: " + hexString.toString());

                    for (int i = 0; i < numRead; i++) {
                        byte receivedByte = buffer[i];
                        if (receivedByte == ACK) {
                            logger.info("SUCCESS: ACK (0x06) received from analyzer - Connection is working!");
                            System.out.println("SUCCESS: ACK (0x06) received from analyzer - Connection is working!");
                            return true;
                        } else if (receivedByte == NAK) {
                            logger.warn("NAK (0x15) received from analyzer - Analyzer is responding but not ready");
                            System.out.println("NAK (0x15) received from analyzer - Analyzer is responding but not ready");
                            return false;
                        } else {
                            logger.info("Unexpected byte received: 0x" + String.format("%02X", receivedByte));
                            System.out.println("Unexpected byte received: 0x" + String.format("%02X", receivedByte));
                        }
                    }
                }

                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            logger.warn("TIMEOUT: No ACK received within " + timeoutMs + "ms. Total bytes received: " + totalBytesReceived);
            System.out.println("TIMEOUT: No ACK received within " + timeoutMs + "ms. Total bytes received: " + totalBytesReceived);
            return false;

        } catch (Exception e) {
            logger.error("Error testing analyzer connection", e);
            System.out.println("Error testing analyzer connection: " + e.getMessage());
            return false;
        } finally {
            analyzerPort.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING, 0, 0);
        }
    }

    private static void processLine(String line) {
        try {
            line = line.replaceAll("[^\\u0020-\\u007E]", "").trim();
            if (line.isEmpty()) {
                return;
            }

            logger.info("Received Line: " + line);

            String[] parts = line.split("\\s+");
            if (parts.length >= 8) {
                String sampleNo = parts[0];
                String patientId = parts[1];
                String k = parts[3];
                String na = parts[4];
                String cl = parts[5];
                String ca = parts[6];
                String ph = parts[7];

                sendSingleResult(patientId, sampleNo, "K", k, 3.5, 5.5);
                sendSingleResult(patientId, sampleNo, "Na", na, 135.0, 145.0);
                sendSingleResult(patientId, sampleNo, "Cl", cl, 98.0, 108.0);
                sendSingleResult(patientId, sampleNo, "Ca", ca, 2.2, 2.7);

            } else {
                logger.warn("Received line format not matching expected pattern: " + line);
            }
        } catch (Exception e) {
            logger.error("Error processing line: " + line, e);
        }
    }

    private static void sendSingleResult(String patientId, String sampleNo, String testCode, String resultValue, double minValue, double maxValue) {
        try {
            DataBundle dataBundle = new DataBundle();
            dataBundle.setMiddlewareSettings(middlewareSettings);

            PatientRecord patientRecord = new PatientRecord(
                    0,
                    patientId,
                    null,
                    "Unknown Patient",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            );
            dataBundle.setPatientRecord(patientRecord);

            ResultsRecord resultsRecord = new ResultsRecord(
                    0,
                    testCode,
                    resultValue,
                    minValue,
                    maxValue,
                    "",
                    "Serum",
                    "mmol/L",
                    null,
                    null,
                    patientId
            );

            dataBundle.addResultsRecord(resultsRecord);

            limsUtils.pushResults(dataBundle);
            logger.info("Result pushed: " + testCode + " for sample: " + sampleNo);
        } catch (Exception e) {
            logger.error("Error sending single result for: " + testCode, e);
        }
    }

    public static void sendWorkingListResponse(WorkingListData workingListData) {
        try {
            logger.info("Sending dynamic working list response to analyzer following ASTM section 6.1 pattern");
            logger.info("Patient: " + workingListData.patientId + ", Sample: " + workingListData.sampleId +
                       ", Tests: " + workingListData.testCodes);

            // Wait for analyzer to be ready to receive our response
            Thread.sleep(500);

            // Step 1: Send ENQ to initiate transmission
            logger.info("Sending ENQ to start working list transmission");
            analyzerPort.writeBytes(new byte[]{ENQ}, 1);
            if (!waitForAck(3000)) {
                logger.error("No ACK received for ENQ - aborting transmission");
                return;
            }
            logger.info("ACK received for ENQ - starting ASTM transmission");

            // Step 2: Send Header (H) record
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
            String headerRecord = "1H|\\^&|||" + middlewareSettings.getAnalyzerDetails().getAnalyzerName() +
                                 "|||||||P|1394-97|" + timestamp;
            sendAstmRecord(headerRecord, 1);

            // Step 3: Send Patient (P) record
            String patientName = (workingListData.patientName != null && !workingListData.patientName.isEmpty())
                               ? workingListData.patientName : "Unknown^Patient";
            String dob = (workingListData.dateOfBirth != null) ? workingListData.dateOfBirth : "";
            String sex = (workingListData.patientSex != null) ? workingListData.patientSex : "U";

            String patientRecord = "2P|1|" + workingListData.patientId + "||" + patientName + "||" + dob + "|" + sex;
            sendAstmRecord(patientRecord, 2);

            // Step 4: Send Order (O) record with test requests
            StringBuilder testOrderBuilder = new StringBuilder();
            if (workingListData.testCodes != null && !workingListData.testCodes.isEmpty()) {
                for (int i = 0; i < workingListData.testCodes.size(); i++) {
                    if (i > 0) testOrderBuilder.append("\\");
                    testOrderBuilder.append("^^^").append(workingListData.testCodes.get(i));
                }
            } else {
                // Default tests if none specified
                testOrderBuilder.append("^^^GLU\\^^^BUN\\^^^CRE");
            }

            String orderRecord = "3O|1|" + workingListData.sampleId + "||" + testOrderBuilder.toString() +
                               "|R||||||A||||" + workingListData.sampleType + "|||||||||O";
            sendAstmRecord(orderRecord, 3);

            // Step 5: Send Terminator (L) record
            String terminatorRecord = "4L|1|N";
            sendAstmRecord(terminatorRecord, 4);

            // Step 6: Send EOT to complete the transmission
            Thread.sleep(50);
            analyzerPort.writeBytes(new byte[]{EOT}, 1);
            logger.info("Working list transmission completed with EOT for sample: " + workingListData.sampleId);

        } catch (Exception e) {
            logger.error("Error sending working list response for sample: " + workingListData.sampleId, e);
        }
    }

    public static void sendEmptyWorkingListResponse() {
        try {
            logger.info("Sending empty working list response (no data found)");

            // Wait for analyzer to be ready
            Thread.sleep(100);

            // Step 1: Send ENQ to initiate transmission
            analyzerPort.writeBytes(new byte[]{ENQ}, 1);
            if (!waitForAck(2000)) {
                logger.error("No ACK received for ENQ - aborting transmission");
                return;
            }

            // Step 2: Send Header (H) record
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
            String headerRecord = "1H|\\^&|||" + middlewareSettings.getAnalyzerDetails().getAnalyzerName() +
                                 "|||||||P|1394-97|" + timestamp;
            sendAstmRecord(headerRecord, 1);

            // Step 3: Send Terminator (L) record with "I" (no information available)
            String terminatorRecord = "2L|1|I";
            sendAstmRecord(terminatorRecord, 2);

            // Step 4: Send EOT to complete the transmission
            Thread.sleep(50);
            analyzerPort.writeBytes(new byte[]{EOT}, 1);
            logger.info("Empty working list transmission completed with EOT");

        } catch (Exception e) {
            logger.error("Error sending empty working list response", e);
        }
    }

    private static void sendAstmRecord(String record, int sequenceNumber) {
        try {
            // Build frame with STX + record + CR + ETX (IndikoPlus format)
            String frameForChecksum = STX + record + CR + ETX;

            // Calculate checksum for the complete frame
            String checksum = calculateChecksum(frameForChecksum);

            // Build complete ASTM message: STX + record + CR + ETX + checksum + CR + LF
            String completeMessage = frameForChecksum + checksum + CR + LF;

            logger.info("Sending ASTM record " + sequenceNumber + ": " + record);
            logger.debug("Complete frame: " + completeMessage.replace(String.valueOf(STX), "<STX>").replace(String.valueOf(ETX), "<ETX>").replace(String.valueOf(CR), "<CR>").replace(String.valueOf(LF), "<LF>"));

            // Send the frame
            byte[] frameBytes = completeMessage.getBytes(ENCODING);
            analyzerPort.writeBytes(frameBytes, frameBytes.length);

            // Wait for ACK from analyzer
            boolean ackReceived = waitForAck(2000);
            if (ackReceived) {
                logger.info("ACK received for record " + sequenceNumber);
            } else {
                logger.warn("No ACK received for record " + sequenceNumber + " - continuing anyway");
            }

            Thread.sleep(100); // Small delay between records

        } catch (Exception e) {
            logger.error("Error sending ASTM record " + sequenceNumber, e);
        }
    }

    private static String calculateChecksum(String frame) {
        String checksum = "00";
        int sumOfChars = 0;
        boolean complete = false;

        for (int idx = 0; idx < frame.length(); idx++) {
            int byteVal = frame.charAt(idx);

            switch (byteVal) {
                case 0x02: // STX
                    sumOfChars = 0;
                    break;
                case 0x03: // ETX
                case 0x17: // ETB
                    sumOfChars += byteVal;
                    complete = true;
                    break;
                default:
                    sumOfChars += byteVal;
                    break;
            }

            if (complete) {
                break;
            }
        }

        if (sumOfChars > 0) {
            checksum = Integer.toHexString(sumOfChars % 256).toUpperCase();
            return (checksum.length() == 1 ? "0" + checksum : checksum);
        }

        return checksum;
    }

    private static boolean waitForAck(int timeoutMs) {
        try {
            byte[] buffer = new byte[1];
            long startTime = System.currentTimeMillis();

            while (System.currentTimeMillis() - startTime < timeoutMs) {
                int available = analyzerPort.bytesAvailable();
                if (available > 0) {
                    int numRead = analyzerPort.readBytes(buffer, 1);
                    if (numRead > 0 && buffer[0] == ACK) {
                        return true;
                    } else if (numRead > 0 && buffer[0] == NAK) {
                        logger.warn("NAK received instead of ACK");
                        return false;
                    }
                }
                Thread.sleep(10);
            }

        } catch (Exception e) {
            logger.error("Error waiting for ACK", e);
        }
        return false;
    }
}
