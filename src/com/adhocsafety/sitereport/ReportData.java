package com.adhocsafety.sitereport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class ReportData {
    static final String[] TABS = {"Details", "Checklist", "Materials", "Remarks", "Photos", "Sign-off"};
    static final String[] DETAILS = {"Report date", "Serial number", "Client name", "Facility / building name", "Type of facility", "Location"};
    static final String[] MATERIAL_SECTIONS = {"Material existing", "Material required", "Material replaced"};
    static final String[][] CHECKS = {
        {"Type of job", "Installation", "Rectification", "Testing & commissioning", "Emergency call", "Maintenance"},
        {"Visit", "1st visit", "2nd visit", "3rd visit", "4th visit"},
        {"Fire alarm system", "Fire alarm system", "Addressable", "Conventional"},
        {"Firefighting systems", "Firefighting system", "Deluge", "Hose reel", "Sprinkler system", "Hydrant", "Kitchen hood", "Foam system", "FM 200"},
        {"Systems interfaced with alarm", "Fire pump", "Lift", "Access", "Garbage", "Gas", "Deluge"},
        {"Emergency, monitoring and pump", "Emergency / exit system", "HASSANTUK", "FM 200", "Monitoring", "Non-monitoring", "Fire pump UL", "Fire pump non-UL"}
    };
    static final String[] TECH_FIELDS = {"Technician name", "Technician mobile", "Technician date"};
    static final String[] ENG_FIELDS = {"Engineer name", "Engineer mobile", "Engineer date"};
    static final String[] CLIENT_FIELDS = {"Client signatory name", "Client signatory mobile", "Client signature date"};

    static boolean detailEnabled(JSONObject data, String key) {
        JSONObject checks = data.optJSONObject("checks");
        switch (key) {
            case "AMC ref. no.": return checks != null && checks.optBoolean("0:5");
            case "Make": return checks != null && checks.optBoolean("2:1");
            case "Loops": return checks != null && checks.optBoolean("2:2");
            case "No. of zones": return checks != null && checks.optBoolean("2:3");
            case "Monitoring brand": return checks != null && checks.optBoolean("5:4");
            case "Non-monitoring brand": return checks != null && checks.optBoolean("5:5");
            case "Pump specs": return checks != null && (checks.optBoolean("5:6") || checks.optBoolean("5:7"));
            default: return true;
        }
    }

    static JSONObject object(JSONObject parent, String key) {
        JSONObject value = parent.optJSONObject(key);
        if (value == null) {
            value = new JSONObject();
            put(parent, key, value);
        }
        return value;
    }

    static JSONArray array(JSONObject parent, String key) {
        JSONArray value = parent.optJSONArray(key);
        if (value == null) {
            value = new JSONArray();
            put(parent, key, value);
        }
        return value;
    }

    static void put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value);
        } catch (JSONException error) {
            throw new IllegalArgumentException(error);
        }
    }

    static void put(JSONArray array, int index, String value) {
        try {
            array.put(index, value);
        } catch (JSONException error) {
            throw new IllegalArgumentException(error);
        }
    }

    static String text(JSONObject object, String key) {
        if (TECH_FIELDS[2].equals(key) || ENG_FIELDS[2].equals(key)) return object.optString(key + " override", object.optString(DETAILS[0])).trim();
        return object.optString(key).trim();
    }

    private ReportData() {}
}
