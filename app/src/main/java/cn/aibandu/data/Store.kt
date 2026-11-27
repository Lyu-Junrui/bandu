package cn.aibandu.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonWriter
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Immutable parsed publication is separate from atomic mutable state. No book-sized Cursor cells. */
class Store private constructor(val context: Context): SQLiteOpenHelper(context,"reader.db",null,1) {
    private val parsedCache=object: LinkedHashMap<String,JSONObject>(4,0.75f,true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,JSONObject>?) = size>2 }
    private val immutableKeys=listOf("segments","chapters","locations","analysisPlan")
    override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY, data TEXT NOT NULL)") }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    private fun readAtomic(file: File): JSONObject {
        if(!file.exists() && !File(file.path+".bak").exists())return JSONObject()
        return JsonReader(AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8)).use { readJson(it) as JSONObject }
    }
    private fun readJson(reader: JsonReader): Any = when(reader.peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also {o->reader.beginObject();while(reader.hasNext()){val key=reader.nextName();o.put(key,readJson(reader))};reader.endObject()}
        JsonToken.BEGIN_ARRAY -> JSONArray().also {a->reader.beginArray();while(reader.hasNext())a.put(readJson(reader));reader.endArray()}
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> reader.nextString().let {it.toLongOrNull()?:it.toDouble()}
        JsonToken.BOOLEAN -> reader.nextBoolean()
        JsonToken.NULL -> {reader.nextNull();JSONObject.NULL}
        else -> error("本地数据格式错误")
    }
    private fun writeJson(writer: JsonWriter,value: Any?) {
        when(value) {
            null,JSONObject.NULL -> writer.nullValue()
            is JSONObject -> {writer.beginObject();value.keys().forEach{key->writer.name(key);writeJson(writer,value.get(key))};writer.endObject()}
            is JSONArray -> {writer.beginArray();for(i in 0 until value.length())writeJson(writer,value.get(i));writer.endArray()}
            is Number -> writer.value(value)
            is Boolean -> writer.value(value)
            else -> writer.value(value.toString())
        }
    }
    private fun writeAtomic(file: File,data: JSONObject) {
        file.parentFile?.mkdirs();val atomic=AtomicFile(file);val out=atomic.startWrite()
        try {val writer=JsonWriter(out.bufferedWriter(Charsets.UTF_8));writeJson(writer,data);writer.flush();atomic.finishWrite(out)} catch(e:Throwable){atomic.failWrite(out);throw e}
    }
    @Synchronized fun read(id: String): JSONObject {
        if(id.startsWith("book:")) {
            val state=readAtomic(File(folder(id),"state.json"))
            if(!state.has("id"))return state
            val parsed=parsedCache[id]?:readAtomic(File(folder(id),"parsed.json")).also{parsedCache[id]=it}
            immutableKeys.forEach { key-> if(parsed.has(key))state.put(key,parsed.get(key)) }
            return state
        }
        return readableDatabase.rawQuery("SELECT data FROM records WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) JSONObject(c.getString(0)) else JSONObject() }
    }
    @Synchronized fun update(id: String, block: (JSONObject)->Unit) {
        val data=read(id);block(data)
        if(id.startsWith("book:")) {
            // Late callbacks after deletion cannot recreate a book.
            if(!data.has("id"))return
            val parsedFile=File(folder(id),"parsed.json")
            val parsed=parsedCache[id]?:if(parsedFile.exists())readAtomic(parsedFile) else JSONObject()
            var changed=!parsedFile.exists()
            immutableKeys.forEach {key->if(data.has(key) && !parsed.has(key)){parsed.put(key,data.get(key));changed=true}}
            if(changed)writeAtomic(parsedFile,parsed)
            parsedCache[id]=parsed
            immutableKeys.forEach { data.remove(it) }
            writeAtomic(File(folder(id),"state.json"),data)
            File(folder(id),"ready").createNewFile()
        } else {
            writableDatabase.insertWithOnConflict("records",null,ContentValues().apply {put("id",id);put("data",data.toString())},SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
    private fun bookFolders() = File(context.filesDir,"books").listFiles().orEmpty()
        .filter {it.isDirectory && File(it,"ready").exists() && (File(it,"state.json").exists()||File(it,"state.json.bak").exists())}

    @Synchronized fun books(): List<JSONObject> = bookFolders().sortedByDescending {File(it,"state.json").lastModified()}
        .map {read("book:${it.name}")}.filter {it.has("id")}

    @Synchronized fun shelfPage(offset: Int, limit: Int): Pair<List<JSONObject>,Int?> {
        val folders=bookFolders().sortedBy { it.name }
        val books=folders.drop(offset).take(limit).map { readAtomic(File(it,"state.json")) }
            .filter { it.has("id") }
        val end=offset.toLong()+limit
        return books to end.takeIf { it<folders.size }?.toInt()
    }

    @Synchronized fun saveReadingPosition(id: String, position: JSONObject, isCurrent: Boolean) {
        if(!read(id).has("id"))return
        update(id) { it.put("position",position) }
        if(isCurrent && read("readingTarget").optString("id")!=id) {
            update("readingTarget") { it.put("id",id) }
        }
    }
    @Synchronized fun delete(id: String) { parsedCache.remove(id);writableDatabase.delete("records","id=?",arrayOf(id));folder(id).deleteRecursively() }
    fun folder(id: String): File {require(id.startsWith("book:") && id.removePrefix("book:").matches(Regex("[A-Za-z0-9-]+"))) {"书籍 ID 非法"};return File(context.filesDir,"books/"+id.removePrefix("book:"))}
    fun config() = read("config")

    /** Both backup entry points hold the same instance lock as read/update, so no concurrent
     *  writer can leave a half state file in the archive or race the directory swap. */
    @Synchronized fun exportRecords(): List<DataBackup.BackupRecord> =
        readableDatabase.rawQuery("SELECT id,data FROM records ORDER BY id",null).use { c ->
            val list=mutableListOf<DataBackup.BackupRecord>()
            while(c.moveToNext())list.add(DataBackup.BackupRecord(c.getString(0),JSONObject(c.getString(1))))
            list
        }
    fun exportBackup(out: java.io.OutputStream,appVersion: String,now: Long): DataBackup.Manifest {
        // Only the small records query needs the lock. Copying books to a snapshot outside the
        // lock keeps a large export from freezing UI writes (reading position, settings, notes).
        val records=exportRecords()
        val tmp=File(context.filesDir,"export-"+java.util.UUID.randomUUID().toString())
        try {
            val snapshot=File(tmp,"books");val books=File(context.filesDir,"books")
            if(books.exists())require(books.copyRecursively(snapshot,overwrite=false)) {"无法创建书架快照，请检查本机存储空间"}
            else require(snapshot.mkdirs()) {"无法创建书架快照"}
            return DataBackup.export(snapshot,records,out,appVersion,now)
        } finally {tmp.deleteRecursively()}
    }

    /** Merge restore: backup books win by id, local-only books and local Keystore keys survive. */
    fun restoreBackup(input: java.io.InputStream): DataBackup.Manifest {
        val tmp=File(context.filesDir,"restore-"+java.util.UUID.randomUUID().toString())
        try {
            require(tmp.mkdirs()) {"无法创建恢复临时目录"}
            // Unpack and verify outside the lock; only the swap and the SQLite transaction are locked.
            return applyRestored(DataBackup.restore(input,tmp))
        } finally {tmp.deleteRecursively()}
    }
    @Synchronized private fun applyRestored(restored: DataBackup.Restored): DataBackup.Manifest {
        val staging=restored.booksDir
        val current=File(context.filesDir,"books")
        val previous=File(context.filesDir,"books-before-restore")
        val localConfig=read("config")
        val hadBooks=DataBackup.prepareBookSwap(current,staging,previous)
        var switched=false
        try {
            DataBackup.swapIn(staging,current);switched=true
            val db=writableDatabase
            db.beginTransaction()
            try {
                restored.records.forEach { record ->
                    val data=if(record.id=="config")DataBackup.mergeConfig(record.data,localConfig) else record.data
                    db.insertWithOnConflict("records",null,ContentValues().apply {put("id",record.id);put("data",data.toString())},SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {db.endTransaction()}
            parsedCache.clear()
            DataBackup.finishBookSwap(previous)
            return restored.manifest
        } catch(t:Throwable) {
            DataBackup.rollbackBookSwap(current,previous,hadBooks,switched)?.let {t.addSuppressed(it)}
            throw t
        }
    }
    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) { instance ?: Store(context.applicationContext).also { instance = it } }
    }
}
