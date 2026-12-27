package moe.shizuku.apicheck

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** The texts from the file, so that a test sees what the user reads. */
object EnglishTexts : Texts {

    private val byName = strings("values")

    private val byId = R.string::class.java.fields.associate { it.getInt(null) to byName[it.name] }

    override fun get(id: Int, vararg args: Any): String = String.format(Locale.ROOT, byId.getValue(id)!!, *args)

    fun strings(folder: String): Map<String, String> {
        val file = File("src/checker/res/$folder/strings.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate {
            nodes.item(it).run { attributes.getNamedItem("name").nodeValue to textContent.replace("\\'", "'").replace("\\\"", "\"") }
        }
    }
}
