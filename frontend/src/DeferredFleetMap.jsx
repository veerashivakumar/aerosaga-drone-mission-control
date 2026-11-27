import { lazy, Suspense, useEffect, useRef, useState } from "react";

const CesiumFleetMap = lazy(() => import("./CesiumFleetMap"));

/** The Cesium viewer is heavy: it loads when the map scrolls into view (same behaviour as before). */
export default function DeferredFleetMap(props) {
  const mapSectionRef = useRef(null);
  const [shouldLoad, setShouldLoad] = useState(false);

  useEffect(() => {
    const element = mapSectionRef.current;
    if (!element || !("IntersectionObserver" in window)) {
      setShouldLoad(true);
      return undefined;
    }

    const observer = new IntersectionObserver(
      ([entry]) => {
        if (entry.isIntersecting) {
          setShouldLoad(true);
          observer.disconnect();
        }
      },
      { rootMargin: "0px" }
    );

    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  return (
    <div ref={mapSectionRef} className="map-slot">
      {shouldLoad ? (
        <Suspense fallback={<div className="map-loading" role="status"><span className="spinner" /> Loading fleet map…</div>}>
          <CesiumFleetMap {...props} />
        </Suspense>
      ) : (
        <div className="map-loading" role="status">The fleet map will load when it enters view.</div>
      )}
    </div>
  );
}

