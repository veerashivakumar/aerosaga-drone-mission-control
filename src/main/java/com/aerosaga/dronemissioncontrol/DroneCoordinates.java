package com.aerosaga.dronemissioncontrol;

final class DroneCoordinates {

    static final double BASE_LATITUDE = 17.385;
    static final double BASE_LONGITUDE = 78.4867;
    private static final double METERS_PER_DEGREE = 111_320.0;
    private static final double PARKING_SLOT_SPACING_METERS = 6.0;
    private static final int PARKING_COLUMNS = 10;
    private static final int PARKING_ROWS = 5;

    private DroneCoordinates() {
    }

    static double[] initialPosition(int droneNumber) {
        int index = Math.max(0, droneNumber - 1);
        int row = index / PARKING_COLUMNS;
        int col = index % PARKING_COLUMNS;
        // Center the parking grid on the shared depot coordinates (BASE_LATITUDE, BASE_LONGITUDE)
        double north = (row - (PARKING_ROWS - 1) / 2.0) * PARKING_SLOT_SPACING_METERS;
        double east = (col - (PARKING_COLUMNS - 1) / 2.0) * PARKING_SLOT_SPACING_METERS;
        double latitude = BASE_LATITUDE + north / METERS_PER_DEGREE;
        double longitude = BASE_LONGITUDE
                + east / (METERS_PER_DEGREE * Math.cos(Math.toRadians(BASE_LATITUDE)));
        return new double[] { latitude, longitude };
    }

    static double[] missionDestination(
            String droneId,
            String missionId,
            String destination) {
        int hash = java.util.Objects.hash(
                missionId,
                destination == null ? "" : destination);
        double angle = Math.floorMod(hash, 360) * Math.PI / 180.0;
        // 5 km to 8 km delivery destinations across Hyderabad radiating from shared depot
        double distance = 5000.0 + Math.floorMod(hash >>> 8, 7) * 500.0;
        double north = Math.cos(angle) * distance;
        double east = Math.sin(angle) * distance;
        return new double[] {
            BASE_LATITUDE + north / METERS_PER_DEGREE,
            BASE_LONGITUDE + east / (METERS_PER_DEGREE
                    * Math.cos(Math.toRadians(BASE_LATITUDE)))
        };
    }
}
