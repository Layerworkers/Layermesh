// Arduino Leonardo + MFRC522, SPI via ICSP header; 3.3 V module and level shifting for 5 V outputs.
// Sends only UID, never reads or modifies manufacturer tag contents.
// Install MFRC522 library in Arduino IDE. Set window focus to Layer Mesh RFID input.
#include <SPI.h>
#include <MFRC522.h>
#include <Keyboard.h>
MFRC522 reader(10,9);
unsigned long lastAt=0;
String lastUid="";
void setup(){SPI.begin();reader.PCD_Init();Serial.begin(115200);Keyboard.begin();}
void loop(){
 if(!reader.PICC_IsNewCardPresent()||!reader.PICC_ReadCardSerial())return;
 String uid="";
 for(byte i=0;i<reader.uid.size;i++){if(reader.uid.uidByte[i]<16)uid+="0";uid+=String(reader.uid.uidByte[i],HEX);}
 uid.toUpperCase();reader.PICC_HaltA();reader.PCD_StopCrypto1();
 if(uid==lastUid&&millis()-lastAt<1500)return;lastUid=uid;lastAt=millis();
 Serial.println(uid);Keyboard.print(uid);Keyboard.write(KEY_RETURN);
 delay(250);
}
