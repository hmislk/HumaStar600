# LIMS API Testing with Postman

## Connection Details
- **LIMS Base URL:** `http://124.43.16.16/rh/api/middleware`
- **Endpoint:** `/test_results`
- **Full URL:** `http://124.43.16.16/rh/api/middleware/test_results`

## Postman Setup
1. **Method:** POST
2. **Headers:**
   - `Content-Type: application/json`
   - `Accept: application/json`

## Sample JSON Payload (based on actual logs - use the exact payload from logs for best results)
```json
{
  "patientRecord": {
    "frameNumber": 0,
    "patientId": "damith2",
    "patientName": "damith2"
  },
  "middlewareSettings": {
    "analyzerDetails": {
      "analyzerName": "HumaStar600",
      "serialNumber": "0001",
      "analyzerId": "1517",
      "analyzerIP": "COM1",
      "analyzerPort": 6,
      "hostPort": 8080,
      "communicationType": "TCP/IP",
      "socketCommunicationType": "Client",
      "resultSendingCriteria": "Sample",
      "automaticResultSending": "Yes",
      "hostQueryInUse": "Yes",
      "multipleHostQuery": "No",
      "sampleIdSendingDelay": "0",
      "resultSendingDelay": "0",
      "qcResultSendingInUse": "Yes",
      "departmentAnalyzerId": "2196161",
      "departmentId": "484"
    },
    "limsSettings": {
      "limsServerBaseUrl": "http://124.43.16.16/rh/api/middleware",
      "username": "buddhika",
      "password": "CHANGE_ME"
    }
  },
  "resultsRecords": [
    {
      "frameNumber": 0,
      "testCode": "Glu",
      "resultValue": 108.3,
      "resultValueString": "108.3",
      "minimumValue": 0.0,
      "maximumValue": 0.0,
      "flag": "N",
      "sampleType": "Serum",
      "resultUnits": "mg/dl",
      "resultDateTime": "202509222146",
      "instrumentName": "HumaStar600",
      "sampleId": "2237677"
    }
  ],
  "orderRecords": [],
  "queryRecords": []
}
```

## Important: Use Exact Payload from Logs
**Always copy the exact JSON payload from the middleware logs for testing!** The middleware logs show:
```
=== FOR POSTMAN TESTING ===
URL: http://124.43.16.16/rh/api/middleware/test_results
Method: POST
Headers: Content-Type: application/json
Body (raw JSON):
[exact JSON payload here]
```

## Enhanced Logging Output
When you run the middleware with a real analyzer, look for these log sections:

### 1. Data Bundle Preparation
```
=== PREPARING DATA BUNDLE FOR LIMS ===
Current Sample ID: 2237696
Current Patient: damith1
Number of Results: 1
Added result to bundle: Glu = 91.0
Calling LIMS API to push results...
```

### 2. LIMS Communication Debug
```
=== LIMS Communication Debug Info ===
LIMS URL: http://124.43.16.16/rh/api/middleware/test_results
HTTP Method: POST
Content-Type: application/json
=== JSON Payload Being Sent ===
{...full JSON payload...}
=== JSON Payload Length: XXXX bytes ===
```

### 3. DataBundle Components
```
=== DataBundle Components ===
Patient ID: damith1
Patient Name: damith1
Number of Results: 1
Result 1: Glu = 91.0 mg/dl (Instrument: HumaStar600, Sample: 2237696)
```

### 4. Server Response
```
HTTP Response Code: 200
=== LIMS Server Response ===
Response Body: {"status":"success",...}
Response Length: XXX bytes
```

### 5. Postman Testing Info
```
=== FOR POSTMAN TESTING ===
URL: http://124.43.16.16/rh/api/middleware/test_results
Method: POST
Headers: Content-Type: application/json
Body (raw JSON):
{...exact JSON payload...}
```

## Troubleshooting
- Check the log file at `D:\HumaStar600\logs\indiko.log` for the exact JSON payload
- Use the "FOR POSTMAN TESTING" section from the logs for exact parameters
- Verify the LIMS server is accessible at the configured URL
- Check if authentication is required (username/password in the payload)