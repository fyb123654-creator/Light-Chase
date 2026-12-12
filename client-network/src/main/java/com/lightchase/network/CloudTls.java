package com.lightchase.network;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/** Only the game endpoint uses this private trust store. Keep WebSocketClient's HTTPS identity check. */
final class CloudTls {
    private CloudTls() {}

    static SSLSocketFactory socketFactory() throws IOException, GeneralSecurityException {
        try (InputStream input = CloudTls.class.getResourceAsStream("/lightchase-cloud.pem")) {
            if (input == null) throw new IOException("Missing cloud certificate");
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(input);
            cert.checkValidity();
            KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
            trust.load(null, null);
            trust.setCertificateEntry("game", cert);
            TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            managers.init(trust);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context.getSocketFactory();
        }
    }
}
