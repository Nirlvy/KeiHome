-- SPDX-License-Identifier: Apache-2.0
-- One 13 s trace per run. Reject clipped windows and process restarts.
WITH runtime AS (
  SELECT t.upid, t.name, sum(s.dur) / 1e6 AS ms
  FROM sched s JOIN thread t USING (utid) JOIN process p USING (upid)
  WHERE p.name = 'com.miui.home' AND t.name IN ('1.ui', '1.raster') AND s.dur > 0
  GROUP BY t.upid, t.name
), frames AS (
  SELECT t.upid, s.ts - lag(s.ts) OVER (PARTITION BY t.utid ORDER BY s.ts) AS gap
  FROM slice s JOIN thread_track tt ON s.track_id = tt.id JOIN thread t USING (utid)
  WHERE t.name = '1.raster' AND s.name = 'QueuePresentKHR' AND s.dur > 0
), counts AS (
  SELECT upid, count(*) AS presents, percentile(gap / 1e6, 95) AS p95 FROM frames GROUP BY upid
), quality AS (
  SELECT (end_ts - start_ts) / 1e9 AS seconds,
         (SELECT (max(ts) - min(ts)) / 1e9 FROM sched) AS sched_seconds,
         (SELECT count(*) FROM stats WHERE severity = 'data_loss' AND value > 0) AS losses,
         (SELECT count(DISTINCT upid) FROM runtime) AS processes
  FROM trace_bounds
)
SELECT CASE WHEN seconds BETWEEN 12.8 AND 13.2 AND sched_seconds >= 12.8
                 AND losses = 0 AND processes = 1
                 AND presents > 0 AND ui.ms IS NOT NULL AND raster.ms IS NOT NULL
            THEN 'ok' ELSE 'reject' END AS window_status,
       round(seconds, 3) AS seconds, round(sched_seconds, 3) AS sched_seconds, losses, processes, presents,
       round(ui.ms, 1) AS ui_ms, round(raster.ms, 1) AS raster_ms,
       round(raster.ms / presents, 3) AS raster_ms_per_present,
       round(p95, 2) AS p95_present_gap_ms
FROM quality LEFT JOIN runtime raster ON raster.name = '1.raster'
LEFT JOIN runtime ui ON ui.upid = raster.upid AND ui.name = '1.ui'
LEFT JOIN counts ON counts.upid = raster.upid;

-- Slice durations overlap. Keep these diagnostics separate from scheduled CPU time.
SELECT t.name AS thread, s.name AS operation, count(*) AS calls,
       round(sum(s.dur) / 1e6, 1) AS elapsed_ms
FROM slice s JOIN thread_track tt ON s.track_id = tt.id
JOIN thread t USING (utid) JOIN process p USING (upid)
WHERE p.name = 'com.miui.home' AND s.dur > 0
  AND s.name IN ('Canvas::saveLayer', 'DestroyImage', 'SurfaceFrame::Encode V:0', 'UI.Paint')
GROUP BY t.name, s.name ORDER BY calls DESC LIMIT 10;
