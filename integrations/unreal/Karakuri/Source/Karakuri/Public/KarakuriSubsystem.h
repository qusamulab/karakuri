#pragma once

#include "CoreMinimal.h"
#include "Subsystems/GameInstanceSubsystem.h"
#include "KarakuriSubsystem.generated.h"

UCLASS()
class KARAKURI_API UKarakuriSubsystem : public UGameInstanceSubsystem
{
    GENERATED_BODY()

public:
    virtual void Initialize(FSubsystemCollectionBase& Collection) override;
    virtual void Deinitialize() override;

    UFUNCTION(BlueprintCallable, Category="karakuri")
    void RegisterField(const FString& Id, const FString& Label, const FString& Kind,
                       const FString& Initial, const FString& Group);

    UFUNCTION(BlueprintCallable, Category="karakuri")
    FString SyncField(const FString& Id, const FString& Current);

    UFUNCTION(BlueprintCallable, Category="karakuri")
    void AllowGameLink(bool bAllowEdits = false);

    UFUNCTION(BlueprintCallable, Category="karakuri")
    void RevokeGameLink();

    UFUNCTION(BlueprintPure, Category="karakuri")
    FString LastLinkError() const;

private:
    void* Bridge = nullptr;
};
