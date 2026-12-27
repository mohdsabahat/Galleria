package dev.sabahat.photos.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Carries the indexing on while the phone charges, when Android allows it. Nothing depends on it: HyperOS may never
 * start it, and the next visit to the app continues where the last one stopped (D-47).
 */
class IndexJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Indexer.init(this)
        if (Indexer.paused) return false
        Indexer.holdForJob { jobFinished(params, false) }
        return true
    }

    /** Unplugged, or out of time: try again at the next charge. */
    override fun onStopJob(params: JobParameters): Boolean {
        Indexer.releaseJob()
        return true
    }

    companion object {
        private const val ID = 1

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return // also while it runs: scheduling again would stop it
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, IndexJob::class.java))
                    .setRequiresCharging(true)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
        }
    }
}
