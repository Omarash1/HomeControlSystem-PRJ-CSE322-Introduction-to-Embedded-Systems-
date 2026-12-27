/******************************************************************************
 * File: buzzer.c
 * Module: Buzzer HAL (bonus component: door alarm + temperature alarm)
 * Description: Active buzzer on PA5, timed with Millis() so the main
 *              loop never waits.
 ******************************************************************************/

#include "buzzer.h"
#include "dio.h"
#include "systick.h"

#define MODE_OFF    0
#define MODE_CHIRP  1
#define MODE_SIREN  2

static uint8_t  mode = MODE_OFF;
static uint32_t startMs;            /* Millis() when the sound started */
static uint8_t  tempOn = 0;         /* 1 = temperature above the limit */
static uint32_t tempStartMs;        /* Millis() when that alarm began  */

/* on = 1 -> sound, on = 0 -> silent */
static void Write(uint8_t on)
{
    DIO_WritePin(BUZZER_PORT, BUZZER_PIN,
                 on ? BUZZER_ACTIVE_LEVEL : !BUZZER_ACTIVE_LEVEL);
}

void Buzzer_Init(void)
{
    DIO_Init(BUZZER_PORT, BUZZER_PIN, OUTPUT);
    tempOn = 0;
    Buzzer_Stop();
}

void Buzzer_Chirp(void)
{
    if (mode != MODE_SIREN)
    {
        mode = MODE_CHIRP;
        startMs = Millis();
        Write(1);
    }
}

void Buzzer_SirenStart(void)
{
    if (mode != MODE_SIREN)
    {
        mode = MODE_SIREN;
        startMs = Millis();
        Write(1);
    }
}

void Buzzer_Stop(void)
{
    mode = MODE_OFF;
    Write(0);
}

void Buzzer_TempAlarm(uint8_t on)
{
    tempOn = on;
    tempStartMs = Millis();
    if (!on && mode == MODE_OFF)
    {
        Write(0);                   /* do not cut a chirp or the siren */
    }
}

void Buzzer_Update(void)
{
    /* unsigned subtraction stays correct when Millis() wraps around */
    uint32_t elapsed = Millis() - startMs;

    if (mode == MODE_CHIRP && elapsed >= BUZZER_CHIRP_MS)
    {
        Buzzer_Stop();
    }
    else if (mode == MODE_SIREN)
    {
        if (elapsed >= BUZZER_SIREN_MS)
        {
            Buzzer_Stop();
        }
        else
        {
            /* even pulse number -> on, odd -> off */
            Write(((elapsed / BUZZER_PULSE_MS) % 2) == 0);
        }
    }
    else if (mode == MODE_OFF && tempOn)
    {
        /* the first 200 ms of every second -> on */
        elapsed = Millis() - tempStartMs;
        Write((elapsed % BUZZER_TEMP_EVERY_MS) < BUZZER_TEMP_ON_MS);
    }
}
