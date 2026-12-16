# Security

If you find a security problem in Jelly Remote, please don't open a public issue. Email
**apps@dabjrllc.com** with what you found and how to reproduce it. You'll get an answer within a few
days, and credit in the release notes if you'd like it.

What the app does on the network: it looks for servers on your local network (a UDP broadcast, and
HTTP requests to the hosts on your Wi-Fi subnet), then talks to the media server you sign in to. A help
link can open the app's website in your browser. There is no analytics or tracking.

It stores the server's access token on the phone, encrypted with an Android Keystore key where the
phone's Keystore works (on the rare phone where it fails, the token is stored unencrypted in the
app's private storage). The app turns off Android's cloud backup of its data.
