package cn.aibandu
import android.app.job.*
import android.content.ComponentName
import android.content.Context
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.BookOverview
import cn.aibandu.data.Store

class AnalysisJob: JobService() {
    @Volatile private var stopped=false
    override fun onStartJob(params: JobParameters): Boolean {
        stopped=false
        AiTasks.analysis.execute {
            val store=Store.get(this)
            for(book in store.books()) {
                if(stopped)break
                if(!book.optBoolean("analysisPaused") && BookOverview.needsGeneration(book))AiEngine(store).analyze(book.getString("id"))
            }
            if(!stopped)jobFinished(params,false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        stopped=true
        AiTasks.active.filterKeys { it.endsWith(":analysis") }.values.forEach { it.cancel() }
        return true
    }
    companion object {
        fun schedule(context: Context) {
            val job=JobInfo.Builder(1001,ComponentName(context,AnalysisJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}
