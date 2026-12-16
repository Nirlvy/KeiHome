-- SPDX-License-Identifier: Apache-2.0
-- Supplement launcher-folder.sql with android.surfaceflinger.frametimeline.
-- Membership can overlap. A queued buffer can still be presented on time.
SELECT a.layer_name, count(*) AS frames,
       count(*) FILTER (WHERE a.jank_type LIKE '%App Deadline Missed%') AS app_misses,
       count(*) FILTER (WHERE a.jank_type LIKE '%Buffer Stuffing%') AS buffer_stuffing,
       count(*) FILTER (WHERE a.present_type = 'Late Present') AS late,
       count(*) FILTER (WHERE a.present_type LIKE '%Dropped%') AS dropped,
       round(percentile(a.dur,95)/1e6,2) AS p95_ms,
       round(percentile(a.dur,99)/1e6,2) AS p99_ms
FROM actual_frame_timeline_slice a JOIN process p USING(upid)
WHERE p.name='com.miui.home' AND a.dur>0 AND a.layer_name IS NOT NULL
GROUP BY p.upid, a.layer_name ORDER BY frames DESC;
