package com.zardov.pricer.mail

import com.zardov.pricer.data.Settings
import org.jsoup.Jsoup
import java.io.InputStream
import java.util.Date
import java.util.Properties
import javax.activation.CommandMap
import javax.activation.DataHandler
import javax.activation.MailcapCommandMap
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.internet.MimeUtility
import javax.mail.search.SubjectTerm
import javax.mail.util.ByteArrayDataSource

class Attachment(val name: String, val bytes: ByteArray)

class Incoming(
    val uid: String,
    val subject: String,
    val receivedAt: Long,
    val body: String,
    val xlsx: List<ByteArray>,
    val hasOtherFiles: Boolean
)

/** Отправка запросов по SMTP и чтение ответов по IMAP. Вызывать не из главного потока. */
class MailClient(private val s: Settings) {

    companion object {
        private var done = false

        @Synchronized
        fun setupMailcap() {
            if (done) return
            val mc = (CommandMap.getDefaultCommandMap() as? MailcapCommandMap) ?: MailcapCommandMap()
            mc.addMailcap("text/html;; x-java-content-handler=com.sun.mail.handlers.text_html")
            mc.addMailcap("text/xml;; x-java-content-handler=com.sun.mail.handlers.text_xml")
            mc.addMailcap("text/plain;; x-java-content-handler=com.sun.mail.handlers.text_plain")
            mc.addMailcap("multipart/*;; x-java-content-handler=com.sun.mail.handlers.multipart_mixed")
            mc.addMailcap("message/rfc822;; x-java-content-handler=com.sun.mail.handlers.message_rfc822")
            CommandMap.setDefaultCommandMap(mc)
            done = true
        }
    }

    init {
        setupMailcap()
    }

    private fun smtpSession(port: Int): Session {
        val pr = s.mailPreset()
        val props = Properties()
        props["mail.smtp.host"] = pr.smtpHost
        props["mail.smtp.port"] = port.toString()
        props["mail.smtp.auth"] = "true"
        if (port == 465) props["mail.smtp.ssl.enable"] = "true" else props["mail.smtp.starttls.enable"] = "true"
        props["mail.smtp.connectiontimeout"] = "20000"
        props["mail.smtp.timeout"] = "30000"
        props["mail.smtp.writetimeout"] = "30000"
        return Session.getInstance(props)
    }

    private fun build(session: Session, to: String, subject: String, body: String, att: Attachment?): MimeMessage {
        val msg = MimeMessage(session)
        msg.setFrom(InternetAddress(s.mailAddress, s.fromName.ifBlank { s.personName }, "UTF-8"))
        msg.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to))
        msg.setSubject(subject, "UTF-8")
        msg.sentDate = Date()
        val mp = MimeMultipart()
        val text = MimeBodyPart()
        text.setText(body, "UTF-8")
        mp.addBodyPart(text)
        if (att != null) {
            val part = MimeBodyPart()
            part.dataHandler = DataHandler(
                ByteArrayDataSource(att.bytes, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            )
            part.fileName = MimeUtility.encodeText(att.name, "UTF-8", null)
            mp.addBodyPart(part)
        }
        msg.setContent(mp)
        msg.saveChanges()
        return msg
    }

    /** Отправляет письмо. Сначала порт сервиса (465), при сбое подключения — 587 с STARTTLS. */
    fun send(to: String, subject: String, body: String, att: Attachment?): String {
        val pr = s.mailPreset()
        var last: Exception? = null
        for (port in listOf(pr.smtpPort, 587).distinct()) {
            try {
                val session = smtpSession(port)
                val msg = build(session, to, subject, body, att)
                val tr = session.getTransport("smtp")
                try {
                    tr.connect(pr.smtpHost, port, s.mailAddress, s.mailPassword)
                    tr.sendMessage(msg, msg.allRecipients)
                } finally {
                    try { tr.close() } catch (e: Exception) { /* ignore */ }
                }
                return msg.messageID ?: ""
            } catch (e: javax.mail.AuthenticationFailedException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("не удалось отправить письмо")
    }

    private class Collected {
        val text = StringBuilder()
        val html = StringBuilder()
        val xlsx = ArrayList<ByteArray>()
        var other = false
    }

    private fun contentText(p: Part): String = when (val c = p.content) {
        is String -> c
        is InputStream -> c.bufferedReader().readText()
        else -> ""
    }

    private fun walk(p: Part, c: Collected) {
        if (p.isMimeType("multipart/*")) {
            val mp = p.content as Multipart
            for (i in 0 until mp.count) walk(mp.getBodyPart(i), c)
            return
        }
        if (p.isMimeType("message/rfc822")) return
        val raw = p.fileName ?: ""
        val name = if (raw.isEmpty()) "" else runCatching { MimeUtility.decodeText(raw) }.getOrDefault(raw)
        val lower = name.lowercase()
        val isAttachment = Part.ATTACHMENT.equals(p.disposition, ignoreCase = true) || name.isNotEmpty()
        when {
            lower.endsWith(".xlsx") -> c.xlsx.add(p.inputStream.readBytes())
            isAttachment -> if (lower.endsWith(".pdf") || lower.endsWith(".xls") || lower.endsWith(".doc") || lower.endsWith(".docx")) c.other = true
            p.isMimeType("text/plain") -> c.text.append(contentText(p)).append('\n')
            p.isMimeType("text/html") -> c.html.append(contentText(p)).append('\n')
        }
    }

    private fun htmlToText(html: String): String {
        val withBreaks = html.replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</tr>|</li>"), "$0\n")
        return Jsoup.parse(withBreaks).wholeText()
    }

    /** Письма с «RFQ-» в теме из папки «Входящие». Помечать прочитанными не нужно. */
    fun fetch(maxMessages: Int = 200): List<Incoming> {
        val pr = s.mailPreset()
        val props = Properties()
        props["mail.imaps.ssl.enable"] = "true"
        props["mail.imaps.connectiontimeout"] = "20000"
        props["mail.imaps.timeout"] = "30000"
        val session = Session.getInstance(props)
        val store = session.getStore("imaps")
        store.connect(pr.imapHost, 993, s.mailAddress, s.mailPassword)
        val out = ArrayList<Incoming>()
        try {
            val inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)
            try {
                val found = inbox.search(SubjectTerm("RFQ-")).toList().takeLast(maxMessages)
                for (m in found) {
                    val subject = m.subject ?: ""
                    val received = m.receivedDate?.time ?: m.sentDate?.time ?: System.currentTimeMillis()
                    val uid = m.getHeader("Message-ID")?.firstOrNull() ?: "$subject|$received"
                    val col = Collected()
                    walk(m, col)
                    val body = if (col.text.isNotBlank()) col.text.toString() else htmlToText(col.html.toString())
                    out.add(Incoming(uid, subject, received, body, col.xlsx, col.other))
                }
            } finally {
                inbox.close(false)
            }
        } finally {
            store.close()
        }
        return out
    }
}
