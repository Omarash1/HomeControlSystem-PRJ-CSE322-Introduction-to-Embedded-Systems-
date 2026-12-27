/******************************************************************************
 * File: buzzer.h
 * Module: Buzzer HAL (bonus component: door alarm + temperature alarm)
 * Description: Active buzzer on PA5.
 *              Chirp  -> one short beep (the alarm was armed)
 *              Siren  -> 0.3 s on / 0.3 s off until disarmed, at most 30 s
 *              Temp   -> 0.2 s beep every second while above the limit
 *              The siren is more urgent: the temperature beep waits for it
 * Wiring: PA5 -> 1 kohm -> NPN base, emitter -> GND, collector -> buzzer -,
 *         buzzer + -> 5 V. PA5 HIGH -> transistor on -> sound
 ******************************************************************************/

#ifndef BUZZER_H_
#define BUZZER_H_

#include <stdint.h>
#include "dio.h"

#define BUZZER_PORT         PORTA
#define BUZZER_PIN          PIN5

/* HIGH for the NPN circuit above (3-pin modules are usually LOW) */
#define BUZZER_ACTIVE_LEVEL HIGH

#define BUZZER_CHIRP_MS     100     /* the confirmation beep on ARM:1    */
#define BUZZER_PULSE_MS     300     /* siren on and off time             */
#define BUZZER_SIREN_MS     30000   /* the siren stops by itself after   */
#define BUZZER_TEMP_ON_MS   200     /* temperature alarm: length of beep */
#define BUZZER_TEMP_EVERY_MS 1000   /* temperature alarm: one beep every */

/* PA5 becomes an output and the buzzer is silent */
void Buzzer_Init(void);

/* One short beep (ignored while the siren sounds) */
void Buzzer_Chirp(void);

/* Starts the siren (keeps running if it already sounds) */
void Buzzer_SirenStart(void);

/* Ends the chirp or siren (the temperature alarm keeps beeping) */
void Buzzer_Stop(void);

/* on = 1: beep while the temperature is above the limit, on = 0: stop */
void Buzzer_TempAlarm(uint8_t on);

/* Call every pass of the main loop: pulses the sounds, ends them on time */
void Buzzer_Update(void);

#endif /* BUZZER_H_ */
