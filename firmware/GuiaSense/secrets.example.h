// Copie este arquivo para "secrets.h" (mesma pasta) e preencha.
// secrets.h está no .gitignore e NUNCA deve ser enviado ao GitHub.
#pragma once

// Firebase (Console > Configurações do projeto > Geral / Realtime Database)
#define FIREBASE_API_KEY      "COLOQUE_SUA_API_KEY"
#define FIREBASE_DATABASE_URL "seu-projeto-default-rtdb.firebaseio.com"

// Rede Wi-Fi PADRÃO (opcional). Só é usada se nenhuma rede tiver sido salva
// pelo portal "GuiaSense-Setup". Deixe "" para sempre usar o portal.
#define WIFI_SSID_PADRAO  ""
#define WIFI_SENHA_PADRAO ""

// Senha da rede Wi-Fi "GuiaSense-Setup" (portal de configuração do Wi-Fi, que o
// óculos cria quando não consegue entrar numa rede). OBRIGATÓRIA: de 8 a 63
// caracteres (exigência do WPA2). Troque por uma senha só sua e anote-a: ela é
// pedida no celular ao conectar nessa rede. Sem isso o firmware não compila.
#define PORTAL_SENHA "TROQUE-ESTA-SENHA"
