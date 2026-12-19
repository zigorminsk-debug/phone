package org.example.phone;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.filter.StanzaTypeFilter;
import org.jivesoftware.smack.packet.Message;
import org.jivesoftware.smack.tcp.XMPPTCPConnection;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.jxmpp.jid.impl.JidCreate;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A deliberately foreground-only connectivity prototype, not a secure messenger. */
public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile XMPPTCPConnection connection;
    private EditText jid, password, host, port, recipient, message;
    private TextView status, transcript;
    private Button connect, send;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);
        TextView title = new TextView(this);
        title.setText("Phone XMPP — прототип"); title.setTextSize(22); root.addView(title);
        TextView warning = new TextView(this);
        warning.setText("Только переписка при открытом приложении. Сообщения без сквозного шифрования; не используйте для конфиденциальных данных.");
        root.addView(warning);
        jid = field(root, "Ваш JID: имя@сервер", false);
        password = field(root, "Пароль", true);
        host = field(root, "Хост сервера (необязательно)", false);
        port = field(root, "Порт (по умолчанию 5222)", false);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        connect = new Button(this); connect.setText("Подключиться"); root.addView(connect);
        status = new TextView(this); status.setText("Не подключено"); root.addView(status);
        recipient = field(root, "JID собеседника", false);
        message = field(root, "Сообщение", false);
        send = new Button(this); send.setText("Отправить"); send.setEnabled(false); root.addView(send);
        transcript = new TextView(this); transcript.setTextIsSelectable(true); root.addView(transcript);
        connect.setOnClickListener(v -> connect());
        send.setOnClickListener(v -> send());
    }

    private EditText field(LinearLayout root, String hint, boolean secret) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        if (secret) input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(input);
        return input;
    }

    private void connect() {
        String user = jid.getText().toString().trim();
        String pass = password.getText().toString();
        String server = host.getText().toString().trim();
        String portText = port.getText().toString().trim();
        if (user.isEmpty() || pass.isEmpty()) { status.setText("Укажите JID и пароль"); return; }
        connect.setEnabled(false); status.setText("Подключение…");
        worker.execute(() -> {
            XMPPTCPConnection candidate = null;
            try {
                int p = portText.isEmpty() ? 5222 : Integer.parseInt(portText);
                if (p < 1 || p > 65535) throw new IllegalArgumentException("Недопустимый порт");
                org.jxmpp.jid.EntityBareJid account = JidCreate.entityBareFrom(user);
                XMPPTCPConnectionConfiguration.Builder builder = XMPPTCPConnectionConfiguration.builder()
                        .setXmppDomain(account.asDomainBareJid())
                        .setUsernameAndPassword(account.getLocalpart().toString(), pass)
                        .setPort(p)
                        .setSecurityMode(ConnectionConfiguration.SecurityMode.required);
                if (!server.isEmpty()) builder.setHost(server);
                candidate = new XMPPTCPConnection(builder.build());
                candidate.addAsyncStanzaListener(stanza -> {
                    Message incoming = (Message) stanza;
                    if (incoming.getBody() != null) append(incoming.getFrom() + ": " + incoming.getBody());
                }, StanzaTypeFilter.MESSAGE);
                candidate.connect().login();
                if (isFinishing() || isDestroyed()) { candidate.disconnect(); return; }
                connection = candidate;
                runOnUiThread(() -> { status.setText("Подключено (TLS)"); password.setText(""); send.setEnabled(true); });
            } catch (Exception e) {
                if (candidate != null && candidate.isConnected()) candidate.disconnect();
                runOnUiThread(() -> { status.setText("Не удалось подключиться. Проверьте адрес, TLS и учётные данные."); connect.setEnabled(true); });
            }
        });
    }

    private void send() {
        String to = recipient.getText().toString().trim();
        String text = message.getText().toString();
        if (to.isEmpty() || text.trim().isEmpty()) return;
        send.setEnabled(false);
        worker.execute(() -> {
            try {
                XMPPTCPConnection active = connection;
                if (active == null || !active.isAuthenticated()) throw new IllegalStateException();
                Message outgoing = new Message(JidCreate.entityBareFrom(to), Message.Type.chat);
                outgoing.setBody(text);
                active.sendStanza(outgoing);
                append("Вы → " + to + ": " + text);
                runOnUiThread(() -> { if (message.getText().toString().equals(text)) message.setText(""); });
            } catch (Exception e) {
                append("Не удалось отправить сообщение. Проверьте JID и соединение.");
            } finally { runOnUiThread(() -> send.setEnabled(true)); }
        });
    }

    private void append(String text) { runOnUiThread(() -> transcript.append("\n" + text)); }

    @Override protected void onDestroy() {
        XMPPTCPConnection active = connection;
        if (active != null) worker.execute(active::disconnect);
        worker.shutdown();
        super.onDestroy();
    }
}
