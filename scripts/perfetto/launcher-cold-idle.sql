-- SPDX-License-Identifier: Apache-2.0
-- Idle can mean no runnable raster work and no frame submissions. Require known threads
-- as well as an independent positive control for graphics tracing in the same process.
-- Capture 28 s with a 192 MiB buffer. Start Home in the first 9 s, leave
-- it untouched until second 22, swipe away and back. Select the only
-- Home process presenting frames during startup or later. process.start_ts
-- can be missing on retail builds. Reject ambiguous or clipped traces.
WITH bounds AS (
  SELECT start_ts+9000000000 AS lo, start_ts+22000000000 AS hi FROM trace_bounds
), windows AS (
  SELECT (end_ts-start_ts)/1e9 AS seconds,
         (SELECT (max(ts)-min(ts))/1e9 FROM sched) AS sched_seconds,
         (SELECT count(*) FROM stats WHERE severity='data_loss' AND value>0) AS losses
  FROM trace_bounds
), presenting AS (
  SELECT DISTINCT t.upid FROM thread t JOIN process p USING (upid)
  JOIN thread_track tt USING (utid) JOIN slice s ON s.track_id=tt.id
  WHERE p.name='com.miui.home' AND t.name='1.raster'
    AND s.name='QueuePresentKHR' AND s.dur>0
), targets AS (
  SELECT t.utid, t.upid, t.name FROM thread t JOIN process p USING (upid)
  WHERE p.name='com.miui.home' AND t.upid IN (SELECT upid FROM presenting) AND t.name IN ('1.ui','1.raster')
), work AS (
  SELECT count(DISTINCT t.upid) AS processes, count(DISTINCT t.name) AS threads,
         sum(CASE WHEN t.name='1.ui' THEN min(s.ts+s.dur,hi)-max(s.ts,lo) ELSE 0 END)/1e6 AS ui_ms,
         sum(CASE WHEN t.name='1.raster' THEN min(s.ts+s.dur,hi)-max(s.ts,lo) ELSE 0 END)/1e6 AS raster_ms
  FROM targets t CROSS JOIN bounds LEFT JOIN sched s
    ON s.utid=t.utid AND s.dur>0 AND s.ts<hi AND s.ts+s.dur>lo
), frames AS (
  SELECT count(*) FILTER (WHERE s.ts<lo) AS pre,
         count(*) FILTER (WHERE s.ts>=hi) AS post,
         count(*) FILTER (WHERE s.ts>=lo AND s.ts<hi) AS presents
  FROM targets t CROSS JOIN bounds JOIN thread_track tt USING (utid)
  JOIN slice s ON s.track_id=tt.id
  WHERE t.name='1.raster' AND s.name='QueuePresentKHR' AND s.dur>0
)
SELECT CASE WHEN seconds NOT BETWEEN 27.8 AND 28.2 OR sched_seconds IS NULL OR sched_seconds<27.8
                 OR losses>0 OR processes<>1 OR threads<>2 OR pre<5 OR post<5 THEN 'reject'
            WHEN presents=0 THEN 'idle' ELSE 'ok' END AS window_status,
       round(seconds,3) AS seconds, round(sched_seconds,3) AS sched_seconds, losses,
       processes, threads, pre, post, presents, round(ui_ms,1) AS ui_ms, round(raster_ms,1) AS raster_ms
FROM windows CROSS JOIN work CROSS JOIN frames;
