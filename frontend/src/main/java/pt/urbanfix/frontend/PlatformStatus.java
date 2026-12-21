package pt.urbanfix.frontend;

import java.util.List;

/** Read-only service availability for the administrator overview. */
interface PlatformStatus {
    Report current();

    enum Availability {
        AVAILABLE("Available"), DEGRADED("Degraded"), UNAVAILABLE("Unavailable");

        private final String label;

        Availability(String label) { this.label = label; }

        public String label() { return label; }
    }

    record Service(String name, int ready, int expected, String metrics) {
        public Availability availability() {
            return ready == 0 ? Availability.UNAVAILABLE : ready < expected ? Availability.DEGRADED : Availability.AVAILABLE;
        }
    }

    /** Dashboard links are null when this deployment mode does not run Grafana. */
    record Report(List<Service> services, String metricsNote, String technicalDashboard, String businessDashboard) {}
}
