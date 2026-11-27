import { useNavigate } from "react-router-dom";
import { useFleet } from "./fleetData";
import DeferredFleetMap from "./DeferredFleetMap";
import { RESTRICTED_ZONES } from "./CesiumFleetMap";
import { Banner, PageHeader } from "./ui";

export default function LiveMap() {
  const navigate = useNavigate();
  const { drones, selectedDrone, selectDrone, apiError } = useFleet();

  return (
    <div className="live-map-page">
      <PageHeader
        title="Live Map"
        subtitle="Real-time drone tracking and airspace monitoring"
      />
      {apiError && <Banner tone="danger">{apiError}</Banner>}
      <div className="live-map-grid">
        <section className="card map-card" aria-label="Fleet map">
          <DeferredFleetMap
            drones={drones}
            selectedDrone={selectedDrone}
            onSelectDrone={selectDrone}
            onOpenDetails={(drone) => navigate(`/drones/${encodeURIComponent(drone.id)}`)}
            restrictedZones={RESTRICTED_ZONES}
            variant="full"
          />
        </section>
      </div>
    </div>
  );
}
