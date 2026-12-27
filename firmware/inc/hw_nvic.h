/* Minimal replacement for TivaWare's inc/hw_nvic.h.
 * startup_ewarm.c only needs the coprocessor access register (turns the FPU on).
 * Values match NVIC_CPAC in tm4c123gh6pm.h. */
#ifndef __HW_NVIC_H__
#define __HW_NVIC_H__

#define NVIC_CPAC               0xE000ED88
#define NVIC_CPAC_CP11_M        0x00C00000
#define NVIC_CPAC_CP11_FULL     0x00C00000
#define NVIC_CPAC_CP10_M        0x00300000
#define NVIC_CPAC_CP10_FULL     0x00300000

#endif
